# Paper roadmap: one composition

Direction: the entire Home is one composition. Wallpaper, typography, icons, light, glass and information all
respond to the same understanding of the picture. The rule for every feature: **automatic by default and
good-looking without setup; every effect can be tuned.**

This file merges the external plan you shared with what is actually in the code (checked 0.17 on `main`).
Corrections to that plan:
- The app is Paper, not "Astra".
- The model runs on LiteRT/TFLite, not ONNX.
- The depth cache held 64 maps, not 16.
- Several items it lists as missing already exist.

## 1. What exists today (verified in code)

| Area | Status in 0.17 | Next |
|---|---|---|
| Depth Anything | ✅ V2 Small (LiteRT, downloaded on demand) | ✅ **0.18: V3 Small optional** (Apache-2.0, native portrait 504×896) |
| Depth cache | ✅ 64 maps in the system cache, keyed by photo id + modified time + crop | ✅ **0.18:** kept with app files, 24 MB budget, keyed by model too |
| Subject separation | ✅ ML Kit subject segmentation plus a depth-only mode | Edge refinement for hair and foliage (later) |
| Wallpaper adaptation | ✅ Colour, contrast, horizon, road, water, light side, depth reading | One shared "scene analysis" record per photo (Phase 1) |
| Parallax | ✅ Depth-mesh parallax, layered camera | — |
| Frosted glass | ✅ 0.17 shared AGSL material: blur, vibrancy, grain, edge light, refracting lip, Auto/Manual darkness | ✅ **0.18: Liquid response** (iOS Liquid Glass / ColorOS style): glass lights and lenses under the finger, surfaces swell and stretch toward a drag and wobble back, swipe speed and tilt sway the layers; tilt-driven light. Tap ripples are optional (off) |
| Liquid glass (clock) | ✅ Per-glyph lens, reflection, Clear↔Frosted finish | — |
| Glass icons | ✅ Bead lens with auto contrast, diffused glow, icon packs | ✅ **0.18:** beads take the finger as their light and squash like gel when pressed. Duotone and Luminous modes (Phase 5) |
| Water | ✅ Submerged face flows continuously and sloshes on movement | — |
| Clock occlusion | ✅ Front, behind subject, near/middle/far depth layers, split around subject | Several occluders at once (Phase 4) |
| Adaptive clock | ✅ Planner picks face, size, position, split and ink from the picture and depth | Procedural composition, regenerate and lock (Phase 4) |
| Double-tap → next wallpaper | ✅ Configurable gestures | ✅ **0.18:** two-finger double-tap → previous wallpaper |
| At a glance | ✅ Context chip, status chips, live items, Station "Now" card | Relevance-ranked glance surface (Phase 6) |
| Suggestions | ✅ Personal learning, notification triggers, routines | Action prediction (Phase 7) |
| System colours | ✅ Every change / Noticeable / Hourly / Daily / Off; launcher colours always follow the picture | Minimum interval and delay while browsing (Phase 1) |
| Own live wallpaper | ✅ The Atmos live wallpaper service, plus Home-only mode | — |

## 2. Depth models
- **V2 Small** (28 MB, int8): quick default.
- **V3 Small** (55 MB, FP16): continuous, more physical depth, with a real sky gradient, cleaner subject edges and ground planes. On a desktop CPU it took about 0.7 s against 0.25 s for V2. Expect a few seconds per *new* photo on a Snapdragon 680. Results are cached, so it never runs during animation.
- Pick it in Settings → Spatial depth. Each model keeps its own maps.
- Later: GPU (CompiledModel) path for V3, normals derived from depth for lighting, and importing external depth maps.

## 3. Phases

| Phase | Work | State |
|---|---|---|
| 1 | Scene-analysis record per photo; pre-read the next wallpapers ✅ (depth, while charging); colour-sync interval | Mostly |
| 2 | V3 option ✅; camera and light from depth ✅ (horizon, roll, pitch, light direction, haze colour); depth light, atmosphere, photo camera ✅; segmentation and depth fusion; edge refinement | 0.18 (fusion later) |
| 3 | Liquid response ✅ (touch light, gel press, drag stretch, slosh from swipes and tilt), tilt light ✅, optional ripples ✅ | 0.18 |
| 4 | Procedural clock ✅ (seeded generator over the planner: type, arrangement, perspective, material, depth), Regenerate ✅, Lock ✅, per-half occluders ✅, digit motion ✅ | 0.18 |
| 5 | Icons: Duotone ✅ and Luminous ✅ modes, touch light ✅; notification pulses | Next |
| 6 | Information surface ✅: relevance scoring, situations from standard Android sources, expand in place with actions, inline reply, hide details | 0.18 |
| 7 | Action prediction ✅ (shortcuts by time, weekday, headphones, charging, car, meeting); routines | 0.18 (routines later) |
| 8 | Gestures and coordinated wallpaper transitions ✅ (zoom-through crossfade, previous wallpaper), drawer rows pour in one after another ✅ | 0.18 |
| 9 | Device testing, frame-time and thermal quality scaling | Ongoing |

## 4. Performance rules
- Models run once per new photo, never during animation.
- Nothing redraws continuously on a still Home. The liquid response is spring physics that runs only while a finger, a swipe or a tilt is moving it, and then sleeps. It reads state in the draw phase only, so it never recomposes. It is off in battery saver and with reduced motion.
- Expensive shaders sample small cached images, not the full photo.
