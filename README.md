# Paper Launcher

**By Evan** · Android 12 and later · ARM64 and 32-bit ARM

Paper Launcher uses the color, lighting and depth of your wallpaper to style the clock, glass, icons and glance. It learns which apps and actions you use throughout the day.

[Download releases](https://github.com/EvanSunde/paper-launcher/releases) · [Build and sign an APK](RELEASING.md)

## Supercharge 0.22 alpha: Wallpaper Browse

On Home, open the Wallpaper editor and tap **Browse**:

- Search by filename, existing scene tags, or measured traits such as “dark” and “warm.”
- Switch among Favorites, Dark, Bright, Quiet, Vivid, Warm and Cool. Tap **Analyze colors**
  to prepare photos in batches of 32, then **Find similar to preview** to match palette and
  composition. Browsing does not change your rotation or apply a photo.
- To spread out look-alikes in Shuffle, turn on **Avoid look-alike wallpapers** in
  **Settings → Wallpaper → Changing**. It uses already analyzed photos only.

Browse reads the selected playlist, needs no new permission or model download, and keeps
its analysis on the device. Older photos copied into Paper may not have a saved filename;
collections still work for them. This alpha does not provide open-ended image descriptions
or include the experimental vision model.

## Paper Launcher 0.18.2

Depth Anything, subject detection and image labeling run in a private `:vision` process.
It exits after 12 seconds without a bound client. Wallpaper pixels and confidence values
pass through shared memory. Cached photos can skip inference, and the first photo stays
on screen while Play services downloads the subject model.

Home filters small tilt changes before redrawing glass. The Submerged clock slows after
its opening animation and pauses under the drawer. Wallpaper thumbnails have a 6 MiB
budget and clock glyphs have an 8 MiB cache. Home drops reusable images when hidden.

To check a phone with Android Platform Tools, run `adb shell sh < tools/profile-paper.sh`
from the repository. Sample Home after a minute at rest, then repeat with another app
covering Home. Compare total PSS and the later CPU samples using the same wallpaper,
clock and power settings. The script also reports the vision worker so you can check
that it exits after photo processing, including any prefetch jobs, finishes.

## Paper Launcher 0.18.1

**Press and hold.** The menu grows out of the icon you pressed, with a gel overshoot, and
shrinks back into it when it closes. The highlight is one glass droplet tinted from the
wallpaper. It glides between items with the leading edge moving first, so it stretches like
the dock's lens, and it is lit under your finger. Items lift as you reach them, and the panel
leans toward your finger if you drag past its edge.

**Drawer.** The pane stretches along its travel when you fling it and relaxes back with a soft
wobble when it stops.

**Clock glass and water.** The Liquid glass and Submerged clocks gain Vibrancy (the colours
seen through the digits are lifted, more on dark photos) and Glow:
- a lit edge on the side facing the light;
- an inner light;
- a bloom in the wallpaper's own colour;
- for Submerged, light shimmering through the water around the digits, only while the water
  moves.

Both are sliders in Glass & effects → Clock glass and water. Glow is off in Battery Saver.

**Spatial depth.**
- **Light styles:** Natural, Golden hour, Moonlight and Rim light.
- **Light follows your finger:** touching the screen turns the photo's surfaces toward your
  finger, like a lamp.
- **Air styles:** Haze, Mist (pale, low along the horizon) and Dusk (warm at the horizon,
  violet above).
- **Fixed:** with Follow the photo's camera, sideways tilt now runs along the photo's horizon.
  The lean was applied the wrong way.
- The light map is now built off the main thread.

**Home gestures.**
- Swipe the glance line, its card or a chip **right to dismiss**. It stays hidden until it
  changes, and Paper learns you don't need it.
- Swipe **left to snooze** for an hour (events: until 10 minutes before they start).
- An Undo pill appears for 4 seconds.
- Swipe an open card down to close it.
- Optionally, a right swipe also clears the notification.

## Paper Launcher 0.18.0

**Liquid response.** Paper's glass now reacts the way iOS Liquid Glass and ColorOS do, not with a
ripple. Glass under your finger gathers light and swells into a lens, with the rim brightening
nearest your finger. The dock, cards, chips, buttons and search bar swell with a gel bounce when
pressed, stretch toward your finger as you drag, and wobble back when you let go. Drawer icons
squash into the glass and overshoot on release. Glass bead icons take your finger as their light
source. A fast swipe or a quick tilt sways the layers: the icons and glance one way, the wallpaper
the other, then everything settles. Drawer columns float at slightly different depths, so a fling
makes the grid sway. Settings → Glass & effects has Liquid response, Response strength and an
optional Tap ripples toggle (off by default). Everything is spring physics that sleeps when nothing
moves, and it switches off in battery saver and with reduced motion.

**Depth Anything 3.** Settings → Spatial depth → Depth model offers V3 Small (55 MB) next to
V2 Small (28 MB). V3 gives continuous, more physical depth, with a real sky gradient and cleaner
subject edges. It takes a few seconds per new photo. Depth maps now live with the app's files,
not in the system cache. They are kept up to a 24 MB budget and stored separately for each model.
Depth for the next few photos is read while charging, so they arrive with their layers ready.

**Light and air from depth.** Paper reads each photo's camera from its depth (horizon, ground lean,
camera angle) and the direction it was lit (by fitting brightness against the surfaces' slopes).
The on-device model gives depth only, so this is a single-photo estimate, not a multi-view pose.
- **Depth light:** surfaces catch a light that starts from the photo's own sun, follows the sun's
  side through the day, and moves as you tilt.
- **Atmosphere:** the distance takes on the colour of its own air.
- **Follow the photo's camera:** parallax runs along the photo's ground and turns around its
  horizon.

Each has its own setting under Spatial depth → Light and air / Camera motion.

**Composed clock.** The clock is generated for each wallpaper instead of picked from fixed faces.
- **What it reads:** where the subject is, empty space, brightness, dominant lines and their lean,
  colour temperature, visual balance, texture, depth layers, horizon and light direction.
- **What it sets:** Roboto Flex weight, width, height and grade, letter spacing, digit scale,
  one line or stacked, a small perspective that follows the photo's lines and horizon, gradient,
  opacity, shadow away from the light, outline, material, and depth placement.
- **Tendencies, not templates:** oversized numerals behind a ridge, thin type behind a head,
  condensed digits between forest layers, refractive digits over water, luminous outlines at night.
- **Several occluders:** hours and minutes can sit behind different depth layers.
- **Regenerate** gives the next distinct good composition. It's in the Clock Studio editor and
  can be mapped to a gesture.
- **Lock** keeps a composition for that photo.
- **Digit motion:** changed digits slide and soften into the next minute.

**Information surface.** The line under the date is now ranked, not a fixed ladder.
- **Situations:** navigation, calls and missed calls, messages (reply / mark read), timers,
  deliveries and downloads, live scores, meetings (countdown, link), the first event of the
  morning, tonight's alarm, headphones (resume, output), charging (time to full), low battery.
- **Ranking:** each item is scored on urgency, importance, the actions available, what you're
  doing, and what you usually tap or ignore. It holds steady so the line doesn't flicker.
- **Sources:** only standard Android facilities (notification categories, actions and styles,
  media sessions, calendar, alarms, battery), so it works with any app that exposes them.
- **Expand in place:** tap the line to open a glass card with 1–3 actions. Urgent items can
  open it by themselves.
- **Suggested actions:** app shortcuts you usually use around now, with headphones or while
  charging, appear as chips and in the drawer.
- **Privacy:** "Hide details on Home" shows only the kind of item. Learning stays on the phone
  and can be forgotten.

**Icons.** Two new colour modes: Duotone (symbols and artwork in two tones from the wallpaper) and
Luminous (the icon becomes the light).

**Motion.** Two-finger double-tap goes to the previous wallpaper (remappable). Changing wallpaper
zooms through: the old photo recedes while the new one settles in. Drawer rows pour in one after
another as it opens.

**Settings.** The Settings app is redesigned for clarity, with previews of each effect. The plan
is in [ROADMAP.md](ROADMAP.md).

## Paper Preview 0.17.0

**Restored.** The long-press menu has its original full-colour wallpaper glass and highlight again
(Light/Dark tones keep the contrast-managed look). Clock placement chooses the pose where the time
reads best, not the largest one that still passes. It prefers one depth plane behind the time,
searches a finer grid, and splits only around a real subject. With a depth map, Auto can again
pick any face; depth adds evidence for Perspective and Cloud.

**One glass material.** The drawer, Station cards, dock, search and widget cards share one frosted
glass with consistent blur, colour lift, fine grain, a thick refracting edge and light along the
edges. Darkness is Auto (just dark or light enough for text over what is behind each pane) or
Manual. The drawer frost no longer mixes in half-sharp photo patches.

**Icons.** Lens icons are real glass beads (Android 13+): they magnify and bend the wallpaper, add
a caustic and a glint, and tint themselves just enough to keep the symbol readable. The glow can
diffuse past the disc, the symbol size is adjustable, and icon packs are supported (Lawnicons and
Arcticons become glowing, wallpaper-tinted line symbols). Drawer icons have their accent colour
and glow back.

**Clock.** Liquid Glass has a Clear to Frosted finish, a light glaze from the wallpaper's colours
and its readability halo. Submerged water keeps flowing while Home is visible and sloshes when the
phone moves.

**Motion and background.** The drawer rises from the bottom edge with the finger and settles on
a spring that carries the release speed, with an optional liquid overshoot. Its apps trail in
behind the pane. Behind an open drawer or Station, the wallpaper blurs, dims and zooms gently;
each is adjustable. Sheets move on springs with a scrim. Launches grow from the icon everywhere,
and returning to Home settles in without a jump.

**Station.** The title bar is gone (Edit Station is at the end). Section labels are quiet text,
cards have their emphasis back, the media card is lit by the album art again, and widget cards
can be Glass, Tinted or None.

**Settings → Glass & effects** has every control in one place: frosted glass, icon glass and icon
pack, background, clock glass and water, Station and widgets. Each section has a reset.

## Paper Preview 0.15.0

- In Clock Studio → Size & position, tap **Pick scene anchor** and then your wallpaper.
  Paper locks the placement per photo. Perspective can follow the selected surface; **Layer at point**
  can let nearer scenery overlap the digits if they remain readable.
- When the clock is split, Clock Studio → Layer has separate **Hours** and **Minutes** choices.
  A half can follow the shared layer, stay in front, or tuck behind a subject or depth plane.
- Wallpaper & Spatial → Spatial depth adds optional **Window perspective** and a selectable
  **Drawer focus** plane and strength. The focus texture uses cached depth once per change,
  not inference while scrolling or swiping. The existing model download is unchanged.
- Icons & Glass lets Line icon symbols use Auto, Wallpaper, White or Black independently in the
  dock and app drawer. Drawer Lens has no dark backing by default; a contrast backing is optional.
- Clock Studio → Finish → **Glass density** weights the refracted wallpaper color without
  making the clock fade, washing out the background color, or replacing the Bend control.

## Paper Preview 0.14.1

Restores the original anchored long-press menu springs: the glass stretches out from the touch
point and folds back into it. Menus keep one palette across each wallpaper, even when opened over
different colors. Wallpaper detail still shows through. Adaptive drawer timing stays unchanged.
Clock Studio and the wallpaper picker have readable control trays without shading the live photo.
Liquid Glass keeps the actual photo color inside the digits, with contrast on the edges instead.

## Paper Preview 0.14.0

- Drawer opening and closing follow the finger. Remaining travel and release velocity set a
  continuous, bounded settle instead of a spring tail. Grab the drawer again to interrupt it.
- Long-press menus use the original wallpaper glass again. Contrast support sits behind labels
  only where needed; it doesn’t cover the menu. Station media uses album art as an accent over
  glass, with the artwork kept in the thumbnail.
- Icons & Glass gives each of Dock and Drawer its own None, Frosted or Lens icon base.
  Home & Dock can center the date and status above the dock.
- Clock Studio edits the visible Home clock and lets you Cancel, Undo, or save the finish for
  a photo or as the default. Liquid Glass reflection and edge lighting are independent.
  Submerged can use the scene waterline, a user-selected height, or no line.
- Spatial guides readable sizing, can compare more than one checked layout in the editor, and
  separately controls subject protection, foreground overlap and surface-following Perspective.
  Uses the existing cached optional model, without a new download.

## Paper Preview 0.13.0

- Wallpaper optics: a frosted drawer uses one cached wallpaper blur; its line-icon glass uses two
  small samples for a curved reflective rim. Liquid Glass bends and reflects the actual wallpaper
  at digit edges. Submerged independently controls its wallpaper lens and tinted water.
- New Settings uses the launcher palette, searchable sections, regular dropdowns, and Station and
  menu contrast previews. Drawer icon size and spacing are independent; Station can use wider
  single-column cards. Drawer focus and app motion controls do not change system theme colors.
- Cached Depth Anything now guides Auto clock placement around smooth planes and sustained ridges,
  and Perspective uses the estimated slope where reliable. Manual clock position and layer still
  take precedence. No model ships in the APK.
- Search no longer shows a recent-app list. Opening or closing the drawer keeps its scroll position.
  App launch uses Android's icon-origin reveal where available; return transitions are OS-controlled.
  Full photo optics require an active Paper wallpaper; other wallpapers can still supply palette colors.

## Paper Preview 0.12.4

Liquid Glass bends and magnifies the wallpaper inside the digits. Adjust the refraction or
turn it off in Clock → Liquid Glass style to keep the original frost. Submerged keeps reflections
soft and close to the waterline. Perspective (formerly Lane) uses scene cues and bounded glyph
warping to fit a scene, without requiring a road. The original icon finish stays unchanged.

## Paper Preview 0.12.3

Restores the pre-redesign icon glass and clock faces, while keeping Spatial and manual clock layers.
The new Settings overview groups related controls and lets you search for a setting by name.
Under Home and dock and Drawer and search you can independently adjust the original frosted
buttons used by line icons. The dock panel, drawer background, and icon glow remain independent.
Liquid Glass retains its original finish and lets you tune or disable the existing lit edge.

## Paper Preview 0.12.1

Long-press the Home clock and choose its actual **Clock layer**: Auto, Front, Behind subject,
or Behind near/middle/far. The last three use cached Spatial depth and progressively cover
the clock with more of the scene without recomputing the model. Manual layer choices no
longer move the clock. If too much of a digit would disappear, Paper lets the text show
through. Save per wallpaper or turn on All wallpapers to set the default.

Spatial no longer applies portrait blur to Home without a believable foreground. The drawer's
depth-focus and wallpaper-reactive glass are separate and stay available.

## Paper Preview 0.12.0

- **Home and dock:** choose icon size (38–62 dp) and whether the launcher expands icons
  after likely mis-taps. The dock fits narrow screens and keeps its prediction order.
- **Drawer and search:** choose wallpaper, neutral, or a custom color; adjust tint strength,
  pick a preset or enter a hex color, and toggle the Next Up grid section or the wallpaper-reactive glass.
  Layout and search settings are in one place.
- **Drawer motion:** the familiar floating glass entrance uses one moving surface and samples the
  cached wallpaper behind it. Keyboard autofocus waits until the sheet has settled.
- **Clock style:** adjust wall-colored ink across the clock styles. Liquid Glass additionally
  exposes the local color bleed, digit fill, and a quieter treatment over a large subject.
- **Spatial:** choose motion strength and whether the drawer softens distant parts of the picture.
  The clock editor holds the scene still so chosen positions and optical faces line up. Try the
  opt-in Depth Anything-only foreground mask for clock layering; ambiguous scenes keep the digits
  clear. The default still uses ML Kit for object outlines and Depth Anything for relative distance.

## Paper Preview 0.11.0

- The prediction-only dock defaults to centered, with the best suggestion on the physical right.
  In **Settings → Home and dock**, choose Centered or Right side and a maximum of 1–5 apps.
  The dock can show fewer when there are not enough strong predictions.
- **Station** keeps tools in the order you set and adds a wallpaper-tinted Now card only when
  there is a real action to take. Explicit actions improve its local time-of-day preferences.
- The **drawer** has a wallpaper-aware backdrop and a stable app grid. It uses one search, with
  direct app matches ahead of secondary actions and a compact Next Up strip when there are
  useful predictions that are not already on Home.
- Optional **Spatial** reads relative depth locally and caches a compressed map for the selected
  photo and crop. Drawer swipes and tilt can move near and far areas by different amounts; far
  detail softens sooner during the drawer gesture. Low-power mode uses the normal stage.
- To try it, choose a photo in Paper's wallpaper tools, then use **Settings → Clock → Spatial
  (experimental) → Download model and enable**. The 27.73 MB INT8 model is not bundled in the APK.
  The download is checksum-verified. Wallpaper pixels are not sent to the model host or a cloud service.
- Spatial uses the Apache-2.0 [Depth Anything V2 Small LiteRT export](https://huggingface.co/litert-community/depth-anything-v2-small).
  It estimates relative distance from one image, not a true 3D reconstruction. A flat or unusable map
  falls back to the existing stage.
- The side-by-side release uses the `app.atmos.launcher.preview` package and is signed separately
  from the normal launcher. A local build or an APK signed with a different certificate cannot replace
  the installed signed preview without uninstalling it first.

## What's new in 0.10.0

- **Prediction-only dock.** The strongest current suggestion is nearest the right thumb. There
  are no pinned slots or generic fillers. Apps remain available in the drawer and search, even
  before usage history is available. The dock stays put while a gesture is active.
- **A more legible wallpaper clock.** Placement and ink follow the scene. The split clock can
  layer the hour and minute independently around the existing subject cutout.
- **Spatial is not part of this build.** This version still uses existing subject segmentation,
  not a downloadable relative-depth model.

## What's new in 0.9.0

- **The clock reads the actual picture.** A planner looks at the real pixels of the wallpaper (brightness,
  fine detail, colour, the subject) and chooses, in one pass: the face, the spot where the digits read best, the
  size that fits there, whether a partial overlap with the subject looks good (depth) or the clock should keep
  clear of it, and light or dark ink for exactly what is behind the digits. Where the background is mixed, a
  soft glow in the opposite tone keeps them readable; the glance line under the clock does the same for itself.
- **Split clock.** Hours and minutes can part around the subject: hours above and minutes below it, or one on
  each side, or diagonally across it, each sized to its own space. Auto when the subject stands between two good
  spots; Settings > Clock turns splitting (and the diagonal placements) on or off, and the clock editor forces it
  per wallpaper.
- **Cutout face.** The wallpaper dims and the digits show the picture at full brightness.
- **Blur background** (depth): everything behind the subject softens as it steps forward, like a portrait.
- **Smooth wallpaper changes.** The new picture crossfades in; the clock fades out, waits until the new picture
  has been read, and comes back once, already in its new place, size and colour, as the depth reveal plays.
- **Home screen only.** Paper can draw its wallpapers on Home itself, so the lock screen keeps its own.
- **Suggestions learn you.** Signal weights are learned from what you open (for one person the time of day
  matters most, for another the app they just left); weekdays and weekends are learned apart; notifications that
  lead you to an app (a sign-in email to your authenticator, a finished download to Files) are learned and that
  app is suggested as soon as such a notification arrives; apps opened from elsewhere count the moment you're back.
  Settings > Privacy and data shows what was learned, with Forget.
- **Settings** are grouped into Clock, Wallpaper, Look and feel, Home and dock, Drawer and search,
  Notifications, AI, Privacy and data.

## What's new in 0.8.0

- **Clock anywhere.** Auto placement now considers every horizontal position, not just left or centre. In the
  editor the clock follows your finger, settles softly on the left margin, centre and right margin (with a guide
  line), and resizes smoothly with a pinch or the Size slider. Position is saved even without the Paper wallpaper.
- **Water and Lane read the picture.** Water finds the waterline and the water's colour: digits stand in the
  water, dry above the surface and refracted below, and the water rises up them on unlock. Lane finds the road's
  middle, how it narrows and which way it leans, and paints the time there in the road's own paint colour.
- **Swipe down** opens notifications on both halves, and only for a deliberate pull or flick.
- **Icon glow** is inside the icon's disc, shaped like the glyph, never cut into a rectangle.
- **Dock:** magnified icons are no longer clipped; slide well above the dock to cancel without opening anything;
  the glass panel can be turned off.
- **Station:** hold and drag cards to reorder; widgets take the height they ask for, report their real size, and
  resize with a drag handle; the widget picker shows previews at their true shape; menus open where you tap.
- **Drawer:** suggestions when you tap search (suggested apps, recent searches, things to try, new apps); a
  "By category" view; icons line up in every row.
- **Motion:** menus grow from and shrink back into where they were opened; a held icon springs back as you start
  gliding.

## What's new in 0.7.0

**Depth you can see.** When the Paper live wallpaper is set, the launcher draws the scene in three layers: the
background (with the area behind the subject filled in), the clock, and the subject cut out at full resolution. On
unlock, after a new wallpaper and after you edit the clock, the scene zooms in and the subject steps in front of the
digits, in sync with the wallpaper. Each layer moves by a different amount as you tilt the phone. The ML Kit model is
downloaded on first use; the clock editor shows its status. Depth now works in Subtle and Balanced too.

**Clock faces that belong to the scene.** Auto picks from the wallpaper's contents: *Water* (refracted under the
surface), *Lane* (painted on a road or track), *Board* (split-flap), *Cloud* (soft, in the sky), *Monolith* (3D block
lit from the scene), *Neon* (night cities), *Liquid glass*, *Poster*, *Outline*. Long-press the clock (or pinch Home) to
edit: drag to move, pinch to resize, pick a face and mode, depth on/off, this wallpaper or all.

**Smoother.** Asks Realme for 90 Hz, ships a baseline profile, lighter glass and icon glow drawing, spring press
feedback on every button.

**Menus and gestures.** Long-press an app: play/pause, its latest notifications and shortcuts first; Paper options in a
submenu. You can lift and slide again on an open menu. Map double-tap, swipe down left/right, two-finger up/down and
pinch to any action or app (Settings → Gestures).

**Drawer.** Filters (Most used, New, categories, Work), sort and grid/list options, unread and new-install dots,
shortcut results in search, and a fixed A–Z scrubber that follows your thumb.

**Station.** Rebuilt cards with staggered motion; the media card is tinted from the artwork, seekable, and play/pause
works after pausing.

**Wallpaper sets per situation or mood.** Bind a playlist to Work, Commute, Home, Wind-down… or a mood; Paper switches
at the next screen-off.

## What's in 0.6.0 (phases 1–6)

**1 · Core launcher.** Adaptive clock (Subtle / Balanced / Expressive, Roboto Flex, per-digit roll), glance line and
status chips, predicted calm dock (≤2 swaps per return, pin per slot, never-suggest), glide-to-select everywhere (dock
lens, long-press menus, A–Z scrubber), velocity-aware drawer, fuzzy command-bar search (initials, typos, calculator,
`timer 5m`, `alarm 6:30 pm`, Settings pages), wallpaper-derived OKLCH palette with contrast guard, line icons with glow.

**2 · Paper live wallpaper.** Playlists (folders, picked photos, smart playlists), watched folders re-scanned at most
once a day, swap at screen-off on your interval, double-tap Home for next, crossfade + settle, system colors reported
from the live wallpaper (follow / lock / off), favorites, keep-for-today, ban, taste-weighted shuffle, darker at night,
wallpaper sheet with hold-and-slide preview, pre-blurred glass backdrop.

**3 · Depth clock.** ML Kit subject segmentation + image labeling, scene grid, clock placed where it stays readable
(per-digit guard against the subject), subject drawn in front of the digits, tilt float, learned clock corrections
(higher / lower / center / bigger / smaller per wallpaper and per kind of scene).

**4 · Station (swipe right) and Home glance.** Notification engine: Live (rides, deliveries, timers, calls, progress),
**Needs you** (important messages and emails you dismissed or left unread, learned per sender), one-tap codes, media
player, reminders (exact alarms), notes with checklists, calendar with join/directions, device (battery estimate,
data, signal, storage, torch), screen time, weather, steps and sleep (Health Connect), latest screenshot, catch-up
digest, widget stacks that learn which widget you want at which hour. Home glance merges the most urgent of these.

**5 · Learning.** Usage-history import (incremental, only while charging/idle), context engine (work / commute /
driving / home / focus / workout / wind-down from time, headphones, car, charging, DND, calendar), negative signals
(ignored suggestions fade), "why this app?" explanations, moods (Calm / Focus / Vivid / Night + your own), auto night
mood, mis-tap detection that enlarges the dock, outdoor glass, Needs-you sensitivity and VIPs, "What Paper knows"
page with per-item Forget, export / restore of everything.

**6 · AI tiers and polish.**
- *Local* (always): all learning above; nothing leaves the phone.
- *On this phone*: Gemini Nano through ML Kit GenAI where Android's AICore offers it (not the Realme 9 4G).
- *Claude* (optional, your own Anthropic API key, encrypted with the Android Keystore, never backed up):
  Claude Opus 5.5 by default (Sonnet 5.5 / Haiku 5.5 selectable), low effort, structured JSON output,
  server-side refusal fallback.
- Features, each with its own switch and a plain local fallback:
  catch-up summary in the Station (off by default; sends unread notification text with codes masked),
  **Describe a vibe** → a mood, **Ask Paper** in search ("remind me to call mom at 7pm", "timer for pasta 9
  minutes", "open spotify") which only performs local actions: timer, alarm, reminder, note, open app, web search, maps.
- A log in Settings shows every request that left the phone and what came back.
- Polish: **mindful pause** (3-second breathing card before apps you mark, with today's open count), opt-in
  **clipboard hints** in the drawer (open a copied link, dial a copied number, search copied words).

Network use includes optional depth model downloads, weather from Open-Meteo and Claude if configured. ML Kit features use Google Play services.

## Install

Download `Paper-Launcher-0.18.1.apk` from the release assets, open it on your phone and allow installation from that source. Open **Paper Launcher** and choose **Make Paper Launcher your home app**. Hold an empty area on Home and select **Wallpaper** to set up your photos and depth clock.

The release package `app.paper.launcher` installs alongside the old `app.atmos.launcher.preview` app. The two installations store data separately.

## Build

Use JDK 17, Android SDK platform 36 and Build Tools 35.0.0. The [manual release workflow](RELEASING.md) signs the release APK. Local builds use the following commands.

```sh
./gradlew :app:assembleDebug           # Installable development build with a .debug suffix
./gradlew :app:assembleRelease         # Unsigned APK in app/build/outputs/apk/release/
./gradlew :app:testDebugUnitTest       # JVM tests and screenshot recording
```

## Layout

```
app/src/main/java/app/atmos/
  core/        motion (springs, fling projection), color (OKLCH, palette), haptics
  data/        apps, icons, usage + dock model, context engine, moods, status, settings, clock corrections
  search/      search engine, calculator, commands
  wallpaper/   live wallpaper service, repo (playlists, folders), scene analyzer (ML Kit), taste model
  notify/      notification listener + hub (Live, Needs you, codes, media, digest), text extractor
  station/     reminders, notes, sources (calendar, device, screen time, weather, captures), health, widgets
  ai/          AI router, Gemini Nano (ML Kit GenAI), Claude (Anthropic Java SDK), key vault
  ui/          controller, root, home (clock, depth layout, glance, pause), drawer, station, wallpaper sheet, glass
```

Roboto Flex is licensed under the SIL Open Font License (see FONT_LICENSE_OFL.txt).
