# Paper Supercharge

Based on Paper 0.18.2 from main. Keep wallpaper appearance separate from behavior learning. Preserve manual choices, layout and hit targets. No public release workflow is needed for this branch.

| Milestone | Acceptance gate |
| --- | --- |
| 0.19 · Visual composition | Cached, local wallpaper materials without another model; diverse clock layouts validated against actual digit masks; manual positions and locks stay per wallpaper; Home photo previews do not apply until confirmed. |
| 0.20 · Prediction | Chronological evaluation against the current predictor, a cold-start fallback, independent controls, and bounded on-device learning. Don't replace the default unless it improves on the comparison. |
| 0.21 · Search | Immediate conventional search, deterministic commands with confirmation where needed, and an independently optional text model only after permission, licensing and performance checks. |
| 0.22 · Vision | Validate an optional image model on Android and Realme-class hardware first; keep text and image embedding spaces separate, and make downloading, indexing and deletion controllable. |
| 0.23 · Integration | Coordinate wallpaper depth with transitions and widget materials, keeping placement and touch targets stable. Benchmark cached scrolling and gesture performance before enabling new effects by default. |

Use **Settings → Icons → Wallpaper-driven materials** to control regional tint and light; the default **Manual** icon treatment preserves current icon choices. Wallpaper shuffle preference learning is off unless enabled separately in Wallpaper settings. The visual path uses existing cached wallpaper data. Existing manual clock edits and locks survive; old cross-wallpaper clock lessons are ignored.

For a local side-by-side build only, pass `-PsuperchargeInstall=true` to Gradle. The result uses `app.paper.launcher.supercharge` rather than the public app ID. A separate signing key then does not interfere with public Paper or Paper Preview. The public release workflow remains unchanged.
