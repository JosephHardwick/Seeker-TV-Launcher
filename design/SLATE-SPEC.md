# Seeker Slate: a clean HOME MODE (idea 2026-10-26)

Status: v1 shipped; v2 (lights) DRAFT, mockup `design/seeker-slate-mockup-v2.html`. Another value of HOME MODE: WHEEL / FLAP / INVADERS / HUNT / PONG / SLATE. Playable mockup: `design/seeker-slate-mockup-v2.html` (arrows = dpad, Enter = OK, hold Enter = item menu, Esc = BACK). Port the layout constants, colors, timings and sound recipes 1:1 from its CSS and JavaScript.

## Idea
The opposite of the dot matrix: an Apple-like home screen. A rotating nature/city photo, an iOS-lock-screen clock, real app artwork in rounded tiles, one moving thing at a time. No grid, no glow dots, no pixel font, no games, no greeting. Same data as the wheel (apps, clock, weather, stats, toasts, settings), new look.

v1 owner notes (2026-10-26, from screenshots of the first draft): ditch the greeting; center the time and weather; rotating nature/city photos behind everything (Google's own screensaver photos if possible); a thicker, translucent clock like the iOS lock screen.

## Look
- Font: **Inter** (SIL Open Font License, bundled in `res/font`). San Francisco is licensed for Apple platforms only, so it can't ship. Tabular figures for the clock and the stats.
- Colors (Apple system dark palette):
  - base #0A0A0C (shown until the first photo loads, and offline with no cache)
  - text #F5F5F7 / secondary #8E8E93 / tertiary #48484A
  - cards over the photo: #1C1C1E at 72% with a 1 px white 8% border; menus #2C2C2E
  - switches on #30D158, destructive #FF453A
- Photo backdrop: full-screen 1920x1080 photo, center-cropped.
  - Rotates every 30 s with a 1.2 s crossfade. Photos are still: no Ken Burns zoom (owner, 2026-10-26: not worth redrawing every frame).
  - Scrim on top for legibility: vertical gradient, black 45% at the top → 20% at 32% → 0 at 48% → 60% at the bottom.
  - Credit bottom left at x=150, baseline y=1010: the photo's place, 20 px weight 500, white 60%, soft shadow.
- Source: Bing's image-of-the-day archive (`https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8`, then `idx=7`; no key). It gives ~15 recent 1920x1080 landscape photos with a caption; use the caption up to " (©" as the credit.
  - Refresh the list once a day. Keep the last 30 photos as JPEGs in the app's cache so it works offline.
  - Google TV's own Ambient mode photos can't be used: they come from Google's private servers through `com.google.android.apps.tv.dreamx`, and its files are private to that app.
  - Later option: a folder of the owner's own photos.
- Easing: focus moves use 300 ms `cubic-bezier(.25,1.25,.5,1)` (a few % of overshoot, tvOS-like); scroll and fades use 350 ms `cubic-bezier(.2,.7,.2,1)`.

## Layout (1920x1080 reference)
- Centered on x=960, iOS lock screen style:
  - date "Monday, October 26", 34 px weight 600, white 85%, top y=92
  - clock "9:41", 230 px weight 600, -3.5% tracking, white 74% (translucent: the photo shows through), soft shadow 0 2 40 black 18%, top y=128 (12-hour, no AM/PM)
  - weather row, top y=382: icon (44 px box) + "68°" (32 px weight 500, white 85%) + "Sunny · Denver" (white 62%), 14 px gaps
  - Icons drawn with Canvas paths: sun = yellow #FFD60A disc + 8 rays; cloud = white union of three circles and a rounded base; rain = cloud + 3 slanted #64D2FF strokes; snow = cloud + 4 white dots; storm = cloud + #FFD60A bolt.
- App row: tiles 336x189 (16:9), corner radius 22, 36 px apart, top y=610, starting x=150.
  - Tile art: the app's TV banner (PackageManager, already loaded in Apps.kt). No banner: its icon centered on a card filled with the brand color.
  - Focused tile: scale 1.14 about its center, shadow 0 30 60 black 60%, 1.5 px inner highlight white 20%. A light sheen (white 18% diagonal band) sweeps across it once, 700 ms, each time it gains focus.
  - Unfocused tiles: 82% brightness.
  - Name under the focused tile only, centered, 30 px weight 500 #F5F5F7, baseline 56 px below the scaled tile's bottom. Fades in 200 ms.
  - Scrolling: the row slides so the focused tile stays inside x 150..1770, 350 ms. Tiles past the right edge bleed off the screen.
- Settings button: circle 72 px, card fill, gear glyph white 80%, at x=1698, y=930. Focused: white fill, dark glyph, scale 1.1.
- STATS FOR NERDS cards (only when ON): top right, right-aligned at x=1770.
  - Card: 360x84, radius 20, card fill, first card at y=92 then 188 / 284.
  - Ring: radius 24, stroke 7, centered at (x0+44, mid).
  - Label 18 px weight 600 uppercase #8E8E93 at (x0+84, y0+32); value "12%" 34 px weight 600 #F5F5F7 at (x0+84, y0+68); detail 20 px #8E8E93 right-aligned to x0+340, baseline y0+68.
  - Colors and the 90% red rule as the wheel's v5 widgets. Same sampling (SysStats), same redraw rules.

## Remote
- LEFT / RIGHT: move focus along the row (stops at the ends). DOWN: settings button. UP: back to the row.
- OK: launch. Hold OK 600 ms: item menu.
- Item menu: a popover under the tile (radius 18, #2C2C2E, 300 wide), rows **Move** / **Hide** (in red) / **Cancel**, 64 px tall. The focused row gets a white 12% fill. UP/DOWN picks, OK confirms, BACK cancels.
  - Move: every tile wiggles (±1.2°, 260 ms alternate, iOS-style). The moving tile stays lifted. LEFT/RIGHT swap it along the row. OK or BACK saves the order.
  - Hide: the tile shrinks to 0 (250 ms) and the row closes the gap. Same hidden set as the wheel.
- BACK on the home screen: nothing.

## Launch
- The focused tile presses in like a button: 94% and back over 220 ms.
- From 120 ms the whole screen fades to black (330 ms, ease). No name screen, no "Opening".
- The launch intent fires at 450 ms, once the screen is dark; the app fades in over it.
- v1 had the tile grow to fill the screen, then a brand-color name screen. Owner, 2026-10-26: TV banners are only ~320x180, so blown up to full screen they look soft, and the name screen didn't fit SLATE.
- If nothing came up, the screen resets after 4 s (MainActivity), and always on return.
- Settings button: opens settings straight away (no growth), like the wheel's gear.

## Settings (Slate style)
Shown when HOME MODE is SLATE; the other modes keep their own settings looks.
- The photo stays behind settings under a #0A0A0C veil at 86%.
- Large title "Settings", 64 px weight 700, x=460, baseline y=160.
- Grouped list, x=460 to 1460, rows 72 px, 20 px text weight 500 → 28 px. Section headers 20 px uppercase #8E8E93. Groups are rounded (radius 22) card-fill blocks with #38383A separators inset 32 px.
- Focused row (tvOS): white fill, #0A0A0C text, scale 1.03, 250 ms.
- Rows: values right-aligned #8E8E93, chevrons for pages, iOS switches (52x32, on #30D158) for SOUND and STATS FOR NERDS. Sections:
  - **General**: System Settings › / Inputs ›
  - **Home**: Home Mode (value) / Sound (switch) / Stats for Nerds (switch)
  - **You**: Name / Weather Location
  - **Apps**: Hidden Apps (count ›) / About ›
- The list scrolls to keep the focused row inside y 230..1000. BACK returns one level.

## Toasts (com.seeker.tv.NOTIFY): not in the first port; SLATE shows the existing toast for now
iOS-style banner, top center: 760 wide, radius 28, #2C2C2E at 96%.
- Left: a 64 px rounded-square icon (radius 14) with a white bell.
- Title 26 px weight 600; body 24 px at 60%; "now" top right 20 px #8E8E93.
- Slides down from above the screen with a 500 ms overshoot ease, holds 4.2 s, slides back up.

## Sound (synthesized, quiet; SOUND setting)
- focus move: sine 1600 Hz, 14 ms, gain 0.035, fast decay
- launch / OK: sine 880→1320 Hz, 60 ms, gain 0.05
- menu open: sine 660 Hz, 40 ms, gain 0.04
- switch: two ticks 30 ms apart

## Build notes
- SLATE is a home screen, not a game: it doesn't fit `GameScreen` (no START, it owns the app list, panel, stats and toasts like SeekerView).
  - `HomeScreen` (HomeScreen.kt): what MainActivity calls on a home screen (`showApps`, `setWeather`, `tick`, `setStats` / `hideStats`, `resetLaunch`, `resetModes`, `onKey`).
  - SeekerView and `SlateView` both implement it. MainActivity builds SLATE the first time it's shown and feeds every built home screen.
  - Lives in `src/main` like the wheel, so every flavor has WHEEL and SLATE. HOME MODE order: WHEEL, SLATE, then the games.
- Canvas at 1920x1080 like the others, but no fixed 60 Hz loop: draw only while something animates (focus spring, sheen, wiggle, takeover, photo crossfade), so a still idle screen costs nothing. The clock ticks once a minute, the stats every 2 s.
- Cache each tile's rounded, scaled banner bitmap once (refresh with the app list), and decode only the current and next photo (RGB_565 is enough), never the whole set.
- Inter: the variable TTF (weight + optical size, ~860 KB) in `assets/fonts`, with its OFL licence next to it (Inter.kt).

## v2: lights (owner, 2026-11-27)
The owner's WiZ bulbs, controlled from SLATE over the local network: two groups, **Overhead** (2 bulbs) and **Lamp** (1).

### Layout changes
- The app row moves up: top y=500 (was 610). The name under the focused tile follows.
- A **lights row**, centered under the app row: one 300x100 toggle per group, radius 28, 24 apart, top y=806.
- The settings button moves onto the lights row's center line (y=856), still at the right edge (x=1734).

### Liquid glass (owner: "more of the liquid glass look, especially in the popup")
Toggles and the detail sheet are glass panes:
- The photo behind them, blurred: the photo is shrunk to 240x135, given three box-blur passes, and stretched back to full screen under the pane's clip. The scrim is drawn over it too, so the glass matches what it sits on.
- A tint, a white sheen fading out over the top half (18% → 0), and a specular rim: 1.5-2.5 px, bright top-left (70%), faint along the middle, 40% bottom-right.
- Toggle off: white 10% tint (clear glass). On: white 78% (milky), with dark text and the bulb icon in the light's color with a glow.
- Focused toggle: scale 1.08 with the spring, a drop shadow (off) or a glow in its color (on), and a brighter rim.

### Remote
- DOWN from the app row lands on the first toggle. LEFT/RIGHT move along the toggles and the settings button. UP goes back to the row.
- OK toggles the group on or off (on key up). **Hold OK 600 ms**: the group's detail sheet.
- **Sheet:** smoked glass (dark 55% tint), 1100x800 at (410, 140), radius 44, over a 35% black veil. It scales in from 92% with the spring.
  - Title (group name, 48 px bold) and a status line ("On · 60% · Green"). An iOS switch top right shows on or off.
  - A brightness bar on the left (260x540, radius 56): its empty part is a lighter glass pane, its fill is the light's color. ▲ ▼ change brightness 10 at a time (10..100%); ▲ on an off light turns it on. OK on the bar toggles power.
  - Right of the bar: WHITES (warm 2700 K, soft 3500 K, daylight 5000 K, cool 6500 K) and COLORS (red, orange, yellow, green, cyan, blue, purple, pink), 112-px circles in a 4x3 grid. Arrows move between them; LEFT from the first column goes back to the bar. OK applies the color (turning the light on). The current one has a ring inside it.
  - Changes go out live: brightness is sent once a held key settles (150 ms). BACK closes the sheet.

### The bulbs (Wiz.kt)
- WiZ local UDP JSON on port 38899: `getPilot` to read, `setPilot` with `state` / `dimming` / `temp` / `r,g,b` to change.
- **Only the owner's bulbs.** Groups are set by MAC over adb, never in the repo:
  ```
  adb shell am broadcast -a com.seeker.tv.SET --es lights "Overhead=<mac>,<mac>;Lamp=<mac>"
  ```
- Other WiZ bulbs on the same network (the owner's sister has some) are never stored or sent anything:
  - Discovery only asks "who are you?" and keeps the answers whose MAC is in a group.
  - Every command goes to one bulb's address, and that address is re-checked against the bulb's MAC first (if not checked in the last 30 s).
  - There's no broadcast "all lights" command.
- State is read when SLATE comes on screen and every 15 s while it's shown, so changes made in the WiZ app show up. A group is on if any of its bulbs is on.
