package com.seeker.tv

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * SLATE's lights: WiZ bulbs controlled over the local network (UDP JSON on port 38899, no cloud, no account).
 *
 * Only the owner's bulbs are ever controlled. Groups and their bulbs are set by MAC address over adb
 * (`am broadcast -a com.seeker.tv.SET --es lights "Overhead=<mac>,<mac>;Lamp=<mac>"`), so they never live in the
 * repo. Other WiZ bulbs on the same network (the owner's sister has some) are never stored or sent anything:
 *  - discovery only asks "who are you?" (getPilot) and keeps the answers whose MAC is in a group;
 *  - every command goes to one bulb's address, and that address is re-checked against the bulb's MAC first
 *    (an address can move to another bulb when the router reassigns it);
 *  - there's no broadcast "all lights" command: a group is its bulbs, one by one.
 * Blocking work runs on its own thread; callbacks come back on the main thread.
 */
class Wiz(ctx: Context) {

    /** One group as shown on its toggle. [swatch] indexes [SWATCHES]; -1 = a color set elsewhere (WiZ app). */
    data class Group(val name: String, val macs: List<String>, val on: Boolean = false, val dim: Int = 100,
                     val swatch: Int = 0, val reachable: Boolean = false)

    /** Whites are color temperatures, colors are RGB; [color] is what the toggle and sheet show. */
    class Swatch(val name: String, val color: Int, val kelvin: Int = 0, val rgb: Int = 0)

    private val prefs = ctx.getSharedPreferences("lights", Context.MODE_PRIVATE)
    private val worker = HandlerThread("seeker-wiz").apply { start() }
    private val bg = Handler(worker.looper)
    private val main = Handler(Looper.getMainLooper())

    /** mac -> address, and when that pairing was last confirmed by the bulb itself. */
    private val ips = HashMap<String, InetAddress>()
    private val confirmed = HashMap<String, Long>()

    @Volatile var groups: List<Group> = load(); private set

    /** Groups as set over adb ("Overhead=aa..,bb..;Lamp=cc.."), in order. Empty = no lights row on SLATE. */
    private fun load(): List<Group> = (prefs.getString("groups", null) ?: "").split(';').mapNotNull { part ->
        val name = part.substringBefore('=').trim()
        val macs = part.substringAfter('=', "").split(',').map { norm(it) }.filter { it.length == 12 }
        if (name.isEmpty() || macs.isEmpty()) null else Group(name, macs)
    }

    /** New groups from the SET broadcast. */
    fun reload() { ips.clear(); confirmed.clear(); groups = load() }

    // ---------- reading ----------
    /** Reads every grouped bulb's state; [done] gets the groups with on / brightness / color. */
    fun refresh(done: (List<Group>) -> Unit) {
        if (groups.isEmpty()) return
        bg.post {
            val updated = groups.map { g -> readGroup(g) }
            groups = updated
            main.post { done(updated) }
        }
    }

    private fun readGroup(g: Group): Group {
        val pilots = g.macs.mapNotNull { mac -> pilot(mac) }
        if (pilots.isEmpty()) return g.copy(reachable = false)
        val lit = pilots.firstOrNull { it.optBoolean("state") } ?: pilots[0]
        return g.copy(
            on = pilots.any { it.optBoolean("state") },
            dim = lit.optInt("dimming", g.dim).coerceIn(10, 100),
            swatch = nearestSwatch(lit),
            reachable = true,
        )
    }

    /** getPilot from one bulb, by MAC; finds its address first if needed. Null = not answering. */
    private fun pilot(mac: String): JSONObject? {
        val ip = addressOf(mac) ?: return null
        val r = request(ip, """{"method":"getPilot","params":{}}""") ?: run { ips.remove(mac); return null }
        val res = r.optJSONObject("result") ?: return null
        if (norm(res.optString("mac")) != mac) { ips.remove(mac); confirmed.remove(mac); return null }  // that address is someone else now
        confirmed[mac] = SystemClock.elapsedRealtime()
        return res
    }

    // ---------- commands ----------
    fun setOn(group: Int, on: Boolean, done: () -> Unit = {}) = command(group, done) { put("state", on) }

    fun setDim(group: Int, dim: Int, done: () -> Unit = {}) = command(group, done) { put("state", true); put("dimming", dim.coerceIn(10, 100)) }

    fun setSwatch(group: Int, swatch: Int, done: () -> Unit = {}) = command(group, done) {
        val s = SWATCHES[swatch]
        put("state", true)
        if (s.kelvin > 0) put("temp", s.kelvin) else { put("r", (s.rgb shr 16) and 255); put("g", (s.rgb shr 8) and 255); put("b", s.rgb and 255) }
    }

    /** One setPilot per bulb in the group, each to an address re-checked against its MAC. */
    private fun command(group: Int, done: () -> Unit, params: JSONObject.() -> Unit) {
        val g = groups.getOrNull(group) ?: return
        val p = JSONObject().apply(params)
        bg.post {
            for (mac in g.macs) {
                val ip = verifiedAddress(mac)
                if (ip == null) { Log.w(TAG, "lights: ${g.name} bulb ${mac.takeLast(4)} not answering, skipped"); continue }
                val r = request(ip, JSONObject().put("method", "setPilot").put("params", p).toString())
                if (r?.optJSONObject("result")?.optBoolean("success") != true) Log.w(TAG, "lights: ${g.name} bulb ${mac.takeLast(4)} didn't confirm")
            }
            main.post(done)
        }
    }

    /** The bulb's address, confirmed by the bulb itself within the last 30 s (else asked again). */
    private fun verifiedAddress(mac: String): InetAddress? {
        val fresh = (SystemClock.elapsedRealtime() - (confirmed[mac] ?: 0L)) < VERIFY_MS
        if (fresh) ips[mac]?.let { return it }
        return if (pilot(mac) != null) ips[mac] else null
    }

    // ---------- discovery ----------
    /** Cached address, else a read-only discovery round that keeps only grouped MACs. */
    private fun addressOf(mac: String): InetAddress? {
        ips[mac]?.let { return it }
        prefs.getString("ip_$mac", null)?.let { s -> runCatching { InetAddress.getByName(s) }.getOrNull()?.let { ips[mac] = it; return it } }
        discover()
        return ips[mac]
    }

    private fun discover() {
        val wanted = groups.flatMap { it.macs }.toSet()
        val e = prefs.edit()
        DatagramSocket().use { s ->
            s.broadcast = true
            s.soTimeout = 300
            val ask = """{"method":"getPilot","params":{}}""".toByteArray()
            repeat(3) {
                for (target in broadcastTargets()) runCatching { s.send(DatagramPacket(ask, ask.size, target, PORT)) }
                val until = SystemClock.elapsedRealtime() + 500
                while (SystemClock.elapsedRealtime() < until) {
                    val buf = ByteArray(1024)
                    val pkt = DatagramPacket(buf, buf.size)
                    try { s.receive(pkt) } catch (x: SocketTimeoutException) { continue }
                    val mac = runCatching { norm(JSONObject(String(pkt.data, 0, pkt.length)).getJSONObject("result").getString("mac")) }.getOrNull()
                    if (mac != null && mac in wanted) {   // other people's bulbs are ignored, never stored
                        ips[mac] = pkt.address
                        e.putString("ip_$mac", pkt.address.hostAddress)
                    }
                }
                if (wanted.all { ips.containsKey(it) }) return@use
            }
        }
        e.apply()
    }

    /** 255.255.255.255 and the local subnet's broadcast address (some networks only pass the latter). */
    private fun broadcastTargets(): List<InetAddress> {
        val out = mutableListOf(InetAddress.getByName("255.255.255.255"))
        runCatching {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (a in nif.interfaceAddresses) if (a.address is Inet4Address) a.broadcast?.let { out += it }
            }
        }
        return out.distinct()
    }

    private fun request(ip: InetAddress, json: String): JSONObject? {
        val bytes = json.toByteArray()
        DatagramSocket().use { s ->
            s.soTimeout = 700
            repeat(3) {   // UDP: a lost packet is normal, try again
                runCatching { s.send(DatagramPacket(bytes, bytes.size, ip, PORT)) }
                val buf = ByteArray(1024)
                val pkt = DatagramPacket(buf, buf.size)
                try { s.receive(pkt); return JSONObject(String(pkt.data, 0, pkt.length)) } catch (x: Exception) { }
            }
        }
        return null
    }

    private fun nearestSwatch(p: JSONObject): Int {
        val temp = p.optInt("temp", 0)
        if (temp > 0) return SWATCHES.indices.filter { SWATCHES[it].kelvin > 0 }.minByOrNull { kotlin.math.abs(SWATCHES[it].kelvin - temp) } ?: 0
        if (!p.has("r")) return -1   // a WiZ scene: shown as "Scene"
        val r = p.optInt("r"); val g = p.optInt("g"); val b = p.optInt("b")
        return SWATCHES.indices.filter { SWATCHES[it].kelvin == 0 }.minByOrNull { i ->
            val c = SWATCHES[i].rgb
            sq(((c shr 16) and 255) - r) + sq(((c shr 8) and 255) - g) + sq((c and 255) - b)
        } ?: -1
    }

    private fun sq(x: Int) = x * x

    companion object {
        private const val TAG = "SeekerTV"
        private const val PORT = 38899
        private const val VERIFY_MS = 30_000L

        fun norm(mac: String) = mac.lowercase().filter { it in "0123456789abcdef" }

        /** The sheet's swatches (mockup v2): four whites, eight colors. [color] is the on-screen dot. */
        val SWATCHES = listOf(
            Swatch("Warm white", 0xFFFFB46B.toInt(), kelvin = 2700), Swatch("Soft white", 0xFFFFD39B.toInt(), kelvin = 3500),
            Swatch("Daylight", 0xFFFFF1DF.toInt(), kelvin = 5000), Swatch("Cool white", 0xFFE1ECFF.toInt(), kelvin = 6500),
            Swatch("Red", 0xFFFF3B30.toInt(), rgb = 0xFF0000), Swatch("Orange", 0xFFFF9500.toInt(), rgb = 0xFF7F00),
            Swatch("Yellow", 0xFFFFCC00.toInt(), rgb = 0xFFD000), Swatch("Green", 0xFF34C759.toInt(), rgb = 0x00FF00),
            Swatch("Cyan", 0xFF32D7FF.toInt(), rgb = 0x00E0FF), Swatch("Blue", 0xFF0A84FF.toInt(), rgb = 0x0040FF),
            Swatch("Purple", 0xFFAF52DE.toInt(), rgb = 0x9000FF), Swatch("Pink", 0xFFFF2D92.toInt(), rgb = 0xFF0080),
        )
    }
}
