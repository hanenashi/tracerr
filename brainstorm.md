# TRACERR — brainstorm and development brief

Updated: 2026-12-05
Status: M1 and M2 are implemented; v0.2.0-rc.1 is the current documented baseline. This brief records the agreed post-M2 refinement backlog B22–B32. The owner will explicitly authorize the next implementation pass. Persistence (M3) remains a separate milestone.

## 1. Purpose

**A digital sheet of tracing paper.**

TRACERR is a small, native Android raster drawing app for manually tracing photographs. The existing workflow is to open a photo in Photoshop on a MacBook, create transparent drawing layers, use a sharp pencil with a single sampled colour, and trace selected details by hand.

The intended result is deliberately human: irregular hard-edged hair strokes, flat blocks of colour, hand-drawn clothing patterns, selective omission of detail and strong visual punch. Do not automate the tracing or beautify the strokes.

The app is not Photoshop, a general painting app, a photo editor or a vector illustration tool. Feature restraint is a permanent product requirement.

## Reference assets (provided by the owner)

The repository includes an actual example of the owner's Photoshop tracing workflow in [assets/](assets/):

- [4vt.psd](assets/4vt.psd) — Photoshop working document containing the base/reference image.
- [A.png](assets/A.png) and [B.png](assets/B.png) — two supplied PNG examples of the tracing results/workflow.

Before implementing M1, inspect the PSD's actual dimensions, layer structure, opacity and reference image, and inspect both PNGs for their hard-edged strokes, colours, transparency and dimensions. Record observations rather than assuming the files' internal properties. Use these as visual targets and realistic test fixtures for the pencil, eyedropper, reference visibility and PNG export. If needed, extract the reference image from the PSD with an external development tool and import it into the prototype as a normal raster image.

PSD support in TRACERR itself is **not** a requirement. These are development/reference assets, not mandatory bundled app resources. Preserve the originals unchanged. The aim is to enable the same manual drawing process on Android, not to reproduce the supplied drawings automatically.

## 2. Core requirements

- Native Android, touch-first, usable in portrait and landscape.
- Import a photograph as an ordinary raster layer, locked by default (configurable). No dedicated reference-layer class in M2.
- Transparent raster drawing layers with normal alpha compositing only.
- Hard, pixel-sharp pencil and eraser, with diameter in actual document pixels. Fully opaque pencil marks and fully transparent erased pixels; no antialiasing, pressure-dependent opacity, smoothing or intermediate brush colours.
- Exact colour eyedropper.
- Multiple ordinary raster layers with adjustable opacity, visibility, ordering (up/down), creation, deletion, selection and individual locking.
- Canvas size settings and cropping; distinguish canvas resizing from image resampling.
- Move and resize individual layers.
- Free viewport rotation with explicit snapping/reset to the original orientation.
- Optional offset drawing cursor for finger drawing.
- Undo and redo.
- Lossless PNG export at native canvas resolution with transparency preserved.
- Offline operation, no accounts, no cloud dependency.

Non-goals: gradients, curves, blend modes other than Normal, brush engines, filters, masks, AI, shape correction, vector paths, text tools, elaborate palettes, automatic tracing, or other general-purpose painting features. No per-stroke opacity controls. Layer opacity is enough.

## 3. Unified layers and reference workflow (agreed M2 direction)

The base photograph is an ordinary raster layer, not a separate kind of layer. This supersedes the original M1 special-reference design. Any layer can be locked, including completed drawing layers. Use one common layer model, rendering pipeline and editing rules.

### Essential layer operations

- Add, select, name/rename, delete and clear drawing layers.
- Show/hide each layer, adjust its normal compositing opacity, and move it up/down in the stack.
- Individual lock/unlock. A locked layer cannot be drawn on, erased, cleared, transformed or deleted without unlocking. Locking does not prevent selection, colour sampling, visibility changes, opacity changes or reordering.
- Clearly distinguish active layer, locked state and hidden state in a compact collapsible layer drawer. Thumbnails, names, eye and lock icons, opacity and simple ordering controls. Avoid groups, masks, blend modes and other general-purpose painting features. Normal Merge Down is confirmed for the next refinement pass (B24); see section 9b.

### Configurable import defaults

- Lock imported base photo: on.
- Initial photo visibility: on.
- Initial photo opacity: suggested 20%, adjustable.
- Automatically add an empty drawing layer above it: on.
- Make these defaults configurable in Settings; changing the defaults should not silently modify existing layers.
- Import at native resolution by default; respect EXIF orientation. Keep original source data intact where practical.
- Importing additional photographs into an existing document as ordinary layers is a natural extension of this model, but still a proposal rather than mandatory scope for the next pass.

### Sampling and export

The eyedropper must be able to sample an individual layer's source colour, ignoring its display opacity and overlays, even when locked. A visible-composite sampling mode is also desirable. Make the sampling source clear; do not couple it to whether a layer is locked. Keep a small automatic history of recent colours as a later convenience.

Locking must be independent of export inclusion. A finished drawing layer may be locked and still exported. M2 implements an independent per-layer **Include in PNG** flag: export composites only visible included layers, and the imported base photo starts excluded. Preserve this behavior. Do not silently export the base photo or exclude a finished locked drawing because of lock state.

Typical use: import photo, automatically get a faded locked base and empty editable layer, sample a colour, trace, hide base to inspect, add layers for separate features, lock completed work and export.

## 4. Drawing engine and pixel integrity

The document is a raster grid, not a collection of vector strokes. Pencil size is specified in document pixels, independent of screen density and zoom. Use a hard binary brush footprint (round by default, exact 1-pixel pencil at size 1). Interpolate between input samples to avoid holes in fast strokes, but do not curve-smooth or antialias the result. Draw only into the active editable layer.

- Normal layer alpha compositing; display opacity must not modify layer source pixels.
- Nearest-neighbour viewport rendering, including high zoom. Fractional zoom and arbitrary rotation can produce display aliasing, but never change stored pixels.
- Pan, zoom and viewport rotation are non-destructive view transformations.
- Layer movement and resizing are separate editing operations. M2 stores placement metadata and prepares an editable document-grid raster on a subsequent stroke into a transformed layer, using nearest-neighbour sampling on the same undo step. Preserve source pixels during previews and avoid cumulative resampling degradation.
- Canvas cropping must not resample pixels. Canvas extent changes should be explicit and undoable; define handling of clipped content before implementation. M2 retains out-of-canvas content and supports expanding bounds; preserve this behavior.
- Export the document in its original coordinate orientation, regardless of viewport rotation or zoom. Preserve exact canvas dimensions; no screen captures or downscaling.
- PNG compression is lossless. Compositing layers with opacity can create intermediate alpha values; reducing layer dimensions cannot preserve every source pixel. Preserve original layer data where possible and never claim otherwise.

Use a shared invertible document-to-view transform for rendering and input. Account for layer offsets/transforms when drawing and sampling. Test edge coordinates and pixel rounding carefully.

## 5. Touch and physical handling

The most important part of the app is how the virtual tracing paper feels on a phone.

### Gestures

- One finger or stylus: active drawing tool.
- Two fingers: simultaneous pan, pinch-zoom and free rotation around the gesture focal point.
- Rotation is continuous, not restricted to right angles. No forced snap during a gesture.
- Tap the rotation indicator: reset to 0 degrees.
- Long-press indicator (proposed): choose 0, 90, 180 or 270 degrees.
- Optional rotation lock, so pinch-zoom and pan do not rotate the view.
- Fit & Reset: centre document, fit it to the available viewport and restore 0 degrees.
- Two-finger tap undo, three-finger tap redo and four-finger tap interface toggle are agreed next-pass shortcuts (B25/B29). Preserve stroke cancellation and navigation; see section 9b for gesture arbitration. Retain visible undo/redo controls in Normal mode.
- Long-press temporary eyedropper is a proposed shortcut; avoid conflicts with ordinary drawing.
- Navigation does not enter drawing undo history.
- Handle single-to-multitouch transitions without an accidental line, stray dot, or jump when one finger lifts. Define how to commit/cancel an in-flight stroke and test it.

### Offset pencil

The user explicitly likes this idea. Provide optional finger-offset drawing so the finger does not cover the target pixel.

- Draw at a crosshair displaced from the touch position, rather than under the finger.
- Offset remains constant in screen space (dp), independent of zoom and rotation.
- Adjustable distance and direction, including zero. M1 defaults offset to off; an offset around 40 dp above the finger is a suggested starting point when enabled; validate on real hardware.
- Pencil, eraser and eyedropper must use the same effective cursor position.
- Show an accurate crosshair/brush footprint, including at high zoom.
- Stylus can use zero offset by default; pressure sensitivity disabled by default.
- Convert the displaced screen point through the inverse viewport transform before mapping to the layer pixel.
- No accidental drawing while manipulating the viewport or settings.

### M1 hands-on feedback: offset preview and precision positioning

The owner has tried M1 on the Pixel and wants to see the actual displaced drawing area before committing marks. A preview must show the actual pencil/eraser footprint at the current zoom and rotation, using the same raster geometry and coordinate mapping as the operation itself.

Historical interaction options from before M2 (do not reopen or implement all of these automatically):

- Direct mode: existing touch-to-draw behaviour remains available.
- Preview mode: touch reveals the footprint without changing pixels; begin the stroke after a small drag threshold. Determine intentional single-dot placement and cancellation behaviour explicitly.
- Precision mode: move the cursor without marking; a separate pencil-down action (e.g. floating control operated by the other thumb) engages drawing, release lifts the pencil. This must not conflict with two-finger navigation.
- Phone movement was raised as an idea, not an agreed feature; favour predictable touch controls and avoid sensor-driven jitter.

M2 implemented offset pre-mark preview: quick tap places a dot, drag past touch slop starts at the displayed footprint, and a stationary long hold can release without painting. A setting retains direct offset drawing. Preserve this behavior unless further hands-on feedback explicitly requests a change. Preview alone must not create pixels or undo entries. Pencil and eraser should behave consistently.

### M1 hands-on feedback: live eyedropper loupe

Requested: while touching/dragging with the picker, show a live, enlarged pixel-sharp view of the sampled location, following the cursor without being obscured by the finger. Highlight the actual selected pixel or sampling footprint and display the live colour swatch. Honour the same effective cursor/offset mapping as drawing and show the real source pixels, not a washed-out opacity preview. M2 confirms selection on release and returns to Pencil.

Proposed sampling choices: exact 1 × 1 pixel (retain this as an essential option), 3 × 3 or 5 × 5 area average for noisy photo colours. Define edge and alpha handling if averages are implemented. Automatic return to Pencil is implemented in M2. A loupe must not change document pixels.

### M1 hands-on feedback: crop and transform

Requested: prepare the base photograph entirely in TRACERR, using ordinary unlocked layer transformations rather than special photo-editing functionality.

Keep these operations distinct:
- Viewport pan/zoom/rotation: changes view only.
- Layer transform: move, resize and rotate the selected unlocked layer independently of the viewport; explicit confirm/cancel, and undo on commit.
- Canvas crop: changes document bounds and export dimensions without resampling pixels; eight draggable crop handles are now confirmed (B22).

Proposed refinements: proportional resizing with optional aspect-ratio unlock, angle snaps, horizontal/vertical flip, reset to original transform, precise pixel canvas dimensions and conventional crop aspect ratios. Preserve source photo data and avoid repeated resampling degradation. M2 implements retained crop pixels and placement-metadata transforms. Exact whole-document pixel resizing (B23) is now confirmed and must keep layer alignment. A general transform-all-layers tool remains deferred. A locked layer must not accidentally move during a transform.

## 6. Minimal GUI

Maximise canvas space. Avoid permanent sidebars, especially on a phone. Proposed layout:

- Top bar: back/project, undo, redo, overflow menu.
- Small zoom and rotation indicators accessible while drawing.
- Bottom toolbar: pencil, eraser, eyedropper, move/transform, crop, layers.
- Current colour swatch and pencil diameter control, labelled in pixels.
- Collapsible layer drawer: thumbnail, name, selection, visibility, opacity, lock/unlock, reorder and add/delete.
- Background checkerboard for transparency; optional white preview.
- Landscape-friendly layout and reachable touch targets.

The post-M2 agreed GUI direction is icon-based, canvas-first Normal and Immersive modes, context-sensitive controls and overlay panels, with direct drag adjustment of brush size. See B26–B32 in section 9b. A floating toolbox is deferred. Prioritise actual use on a phone over a polished but cumbersome UI.

## 7. Project storage and export

Proposed portable project format: a .tracerr ZIP archive containing ordinary PNG layers plus JSON metadata.

    portrait.tracerr
      project.json
      sources/ (optional preserved original import assets)
      layers/
        001.png
        002.png
        003.png
      preview.png (optional)

JSON should include a schema version, document dimensions, layer IDs/names, ordering, opacity, visibility, offsets/transforms, lock state and independent export inclusion metadata. Do not require a special reference-layer role in the M2 model. Save source assets and raster layers losslessly where applicable. Internal autosave may use a working directory instead of rewriting the whole ZIP every stroke. Use atomic saves, recovery from interruptions and Android's system document picker for import/export.

Export options:
1. Transparent PNG, visible layers marked Include in PNG, with the base photo excluded by default (implemented in M2).
2. White background PNG.
3. ZIP of individual transparent PNG layers for Photoshop or other editors, preferably aligned to document coordinates or accompanied by offset metadata.

No forced background or reference inclusion. Preserve source document resolution. Editable layer pixels are separate from flattened export; export does not modify the project.

## 8. Suggested technical direction (CLI may refine)

- Kotlin, native Android.
- M1 uses a native Kotlin app with a custom Android View. Continue the working implementation; do not rewrite it into Compose solely because it was suggested in the initial brainstorm. Choose the simplest reliable rendering/input integration.
- ARGB_8888 bitmaps for initial storage; ensure correct alpha handling, no filtering/antialiasing where prohibited.
- Changed-region or tile-delta undo instead of full-document snapshots for each stroke. One undo entry per completed stroke; layer operations also undoable.
- Avoid expensive full-layer or full-document allocations on every motion event. Invalidate only as necessary; keep input responsive.
- A 4000 x 3000 RGBA bitmap is about 46 MiB before overhead; multiple layers and history can quickly exhaust app memory. Start simple, use a bounded history, measure on device, add tiled storage if demonstrated necessary.
- Keep rendering, document state, input/gestures, persistence and UI separated enough to test independently, without premature framework or plugin abstractions.
- No Internet permission needed for the core app. No unnecessary runtime permissions.

## 9. Implementation milestones

### M1 — physical drawing prototype (implemented baseline; retain behaviour)

- Bootstrap a minimal buildable native Android app.
- Import a real photograph and add one transparent drawing layer.
- Pencil, eraser, adjustable pixel diameter, colour swatch and exact reference eyedropper.
- Reference opacity and visibility.
- Pinch-zoom, pan, free viewport rotation, explicit 0-degree reset/snap controls, rotation lock and Fit & Reset.
- Adjustable offset cursor.
- Undo/redo for strokes.
- Transparent PNG export at document dimensions.
- Test the actual drawing feel on a real Android phone before proceeding.

### M2 — layers and canvas editing (implemented baseline)

Confirmed direction: unified ordinary raster layers with individual locking, configurable base photo import defaults, multiple layers, visibility, opacity, names, selection, add/delete/clear and ordering; layer move/resize/rotation and canvas crop; pre-commit offset footprint preview and live eyedropper loupe. Keep normal compositing only. See sections 3 and 5 for agreed requirements versus open UX proposals. Implemented in v0.2.0-rc.1; see development.md for the actual implementation, tests and handset feedback. Preserve existing behavior.

### M2 refinement pass — editing ergonomics and canvas-first GUI

B22–B31 below are agreed next-pass scope, B32 is deferred. Do not automatically advance to project persistence or unrelated features. The owner must explicitly authorize implementation.

### M3 — persistence and workflow polish

Portable project format, reliable autosave/reopen, crash recovery, additional export options, recent colours and UI refinements. Move basic persistence earlier if needed to avoid losing substantial test drawings.

### Acceptance checks for M1 (retain as regression checks)

- A 1-pixel diagonal stroke contains only the exact selected colour and transparent background, without gaps or antialiased edges.
- Eraser clears pixels rather than painting white.
- Sampling a reference pixel at 30% displayed opacity returns the same source colour as at 100%.
- Pencil diameter in document pixels remains unchanged at different zoom levels.
- Cursor and actual mark coincide at 0, 90 and arbitrary angles (e.g. 37 degrees), at multiple zooms and with offset enabled/disabled.
- Rotation and pinch gestures introduce no stray marks; navigation never consumes undo entries.
- After navigation alone, underlying raster data remains identical. PNG export has unchanged document dimensions and orientation and excludes the reference by default.
- Undo/redo restores pixel contents exactly.
- Real-phone tests include rapid strokes, multitouch transitions, landscape and a multi-megapixel photo. Measure responsiveness and memory; do not invent results.

## 9a. Historical M2 brainstorming backlog after M1 hands-on use

| IDs | Item | Status |
| --- | --- | --- |
| B01–B02 | Live offset pencil/eraser footprint; position before committing a mark | Implemented in M2 |
| B03 | Live pixel-sharp eyedropper loupe | Implemented in M2 |
| B04–B05 | Area-average sampling; automatic return to pencil | Average sampling deferred; return to Pencil implemented |
| B06–B07 | Canvas crop; base photo move/resize/rotation | Implemented in M2; refine in B22 |
| B08–B10 | Non-destructive transforms/crop; exact dimensions/aspect ratios; transform all layers together | M2 placement metadata and retained crop pixels; exact resizing B23; general group transform deferred |
| B11–B16 | Multiple drawing layers; visibility; opacity; ordering; selection; add/delete/clear | M2 layer-system baseline; see development.md |
| B17–B19 | Unified ordinary layer model; lock/unlock; configurable photo import defaults | Implemented in M2 |
| B20 | Additional images imported as layers | Proposed |
| B21 | Export inclusion independent of lock | Implemented: Include in PNG flag |

Retain M1 and M2 pixel-integrity and gesture regression checks. Verify that preview-only actions create no marks, the picker loupe and actual sample agree at different zoom/rotation/offset settings, lock prevents all destructive layer edits but permits sampling and opacity/visibility/reordering, layer stacking and alpha compositing work, crop/export dimensions match, and transforms/crop are undoable. Verify import defaults and the agreed photo-exclusion workflow. Report physical-device checks separately from emulator tests.

## 9b. Agreed post-M2 refinement backlog (2026-12-05)

| ID | Feature | Scope |
| --- | --- | --- |
| B22 | Eight directional crop handles | Core |
| B23 | Exact pixel resizing, free or proportional | Core |
| B24 | Normal Merge Down | Core |
| B25 | Two-finger undo, three-finger redo | Core |
| B26 | Icons instead of toolbar text | Core |
| B27 | Live pixel-perfect pencil/eraser size preview | Core |
| B28 | Immersive fullscreen drawing mode | Core |
| B29 | Four-finger interface toggle | Core |
| B30 | Context-sensitive controls and overlay panels | Core |
| B31 | Direct drag adjustment of brush diameter | Core |
| B32 | Compact floating toolbox | Deferred |

### B22 — Crop handles

Replace cumbersome crop controls with eight draggable anchors on the crop rectangle.

- Four corner handles change both document X and Y bounds. Left/right midpoint handles change X only; top/bottom midpoints change Y only. The opposite edge(s) remain stationary.
- Dragging inside the rectangle moves it without changing dimensions; dragging outside navigates the viewport. Keep two-finger navigation available without changing the crop.
- Anchors and generous invisible touch targets stay usable in screen space regardless of zoom. Use the inverse viewport transform so the constraints refer to document axes, even on a rotated canvas.
- Display resulting integer pixel dimensions while dragging. Dim the excluded area. Prevent invalid/zero-sized bounds and accidental strokes.
- Apply/cancel explicitly; one undo step on apply. Cropping changes document bounds only, not resolution or stored layer pixels. Preserve M2's retained out-of-canvas pixels and Bounds recovery.

### B23 — Exact resulting pixel dimensions / resize

Provide a distinct document image resize operation with editable positive integer Width (X) and Height (Y) in pixels.

- Free mode: both values are independently editable.
- Width-driven proportional mode: X = user-entered number, Y = automatic.
- Height-driven proportional mode: Y = user-entered number, X = automatic.
- Automatic dimensions preserve the current cropped document aspect ratio (round to whole pixels, minimum one). Do not accumulate rounding errors by using a previous preview as the ratio source. Show resulting dimensions before confirmation.
- Crop/bounds changes are not resampling. Resizing changes actual document resolution and all layer placements consistently; it is not viewport zoom or an individual layer transform. Keep the base photo and drawing aligned, including locked layers. Preserve nearest-neighbour pixel edges and alpha; do not introduce smoothing. Explain when resampling is unavoidable.
- Preview and validate dimensions/allocation before commit. Cancel without changes; undo restores prior document dimensions and pixels. Preserve original/retained data as far as the current architecture safely permits; do not silently discard off-canvas content or exceed memory limits. Explicit document-wide resize may affect locked layers, unlike individual edits; document this distinction.

### B24 — Normal Merge Down

Combine the active layer with the immediately underlying layer using normal alpha compositing only. Respect both layers' opacity, per-pixel alpha, positions and transforms. Preserve the visible combined result as closely as raster precision permits. Bake opacity into pixels and set merged layer opacity to 100%; make it active. Undo/redo the entire operation in one step, restoring both layers and their metadata.

Disable merge if either layer is locked or hidden. Do not silently change export eligibility if the source layers have different Include in PNG flags: the safe proposed default is to disable that merge and explain why until the owner chooses a different policy. For matching flags, retain that flag. Preserve retained off-canvas content wherever practical and reject unsafe allocations. Place Merge Down in the layer context menu or conventional icon control. No blend modes, flatten-all, merge groups or other advanced merging.

### B25/B29 — Gesture shortcuts and Android Back

- Two-finger quick tap: undo the last completed edit.
- Three-finger quick tap: redo.
- Four-finger quick tap: toggle Normal/Immersive interface.
- Retain the owner's valued M2 second-finger cancellation: if a drawing stroke is already in progress, a second finger rolls it back without an undo entry. That touch sequence must not also undo a previous edit or invoke redo/UI toggle.
- Pan/pinch/twist remain navigation, not taps. Define timing, pointer-count and movement thresholds using sensible Android touch slop. Handle near-simultaneous finger arrivals without committing stray dots. Recognize tap gestures once per sequence (after release, using the maximum finger count and eligibility), not prematurely at two pointers when a third or fourth may follow. Suppress drawing until all pointers lift. Preserve existing deliberate single-dot placement.
- Retain visible undo/redo buttons in Normal mode and configurable gesture shortcuts. No new gesture should conflict with crop/transform/modal controls or the eyedropper.
- Keep conventional Android Back: dismiss open panel, cancel a modal operation, or leave the editor with an unsaved-work warning where needed. Do not hijack Back as undo.

### B26/B28/B30 — Canvas-first interface

Use established mobile drawing app patterns for inspiration, not a general customizable workspace.

- Normal mode: replace permanent tool text buttons with familiar, consistent monochrome outline icons. Preserve existing amber active-tool accent; visually disable unavailable operations. Retain numeric labels (px, angle, opacity, dimensions), layer names and text where an icon would be ambiguous. Long-press help/tooltips and accessible descriptions; generous touch targets even when glyphs are small.
- Immersive mode: hide toolbars and Android system bars for maximum drawing space; leave a small discoverable restore control in addition to the four-finger toggle. Respect Android insets and system navigation. Make exit from immersive reliable.
- Context-sensitive controls: show size/colour for pencil and eraser as appropriate, sampling source for picker, crop dimensions/apply/cancel for crop, placement/scale/rotation for transform, and a dismissible layer overlay for layers. Hide unrelated controls. Keep the interface simple and consistent in portrait and landscape.
- **Opening, closing or hiding controls must not unexpectedly shift, resize, refit or reposition the artwork.** Preserve the viewport transform and screen-space anchor across panels, toolbar visibility and immersive transitions; only explicit navigation/Fit should change the view. Prevent panel touches from reaching drawing tools.
- B32 compact floating toolbox is deferred. Implement Normal and Immersive only; no elaborate draggable/customizable workspace.

### B27/B31 — Live brush diameter and direct adjustment

Replace bulky modal size dialogs with a compact overlay or direct brush-size control. Tap for exact integer pixel input; hold/drag horizontally to adjust the diameter directly (a compact slider can remain available). Keep numeric feedback and the photo visible. Remember pencil and eraser sizes independently.

- Show the live footprint directly over the current canvas, preferably at the last valid cursor position or the viewport centre if unavailable.
- The footprint must be the exact binary rasterized brush, with visibly stepped/pixelated edges at high zoom, not a smooth vector circle. Reuse the same brush geometry and document-to-view mapping as actual pencil/eraser strokes and existing offset previews. A 1 px tool corresponds to exactly one document pixel at any zoom/rotation.
- Render with nearest-neighbour/no antialiasing for the footprint; pencil preview uses the selected colour and eraser uses a contrasting non-destructive indicator that still represents the exact pixel mask. A separate contrast aid must not misrepresent which pixels will change.
- Preview updates live while changing diameter, at actual canvas zoom/rotation. Dismiss after adjustment; never paint, erase, modify layers or create undo entries. Do not pass control drags through to canvas input.

### Refinement acceptance checks

Retain all nine M2 instrumentation tests and earlier pixel-integrity checks. Add focused regression coverage:
- All eight crop anchors move the correct document axes at arbitrary view rotation/zoom; move preserves size; crop cancel and undo recover original bounds and retained pixels.
- Free resize and width/height-driven proportional resize yield the exact requested dimensions and matching export dimensions; layer alignment, transparent pixels, lock metadata and undo/redo survive. Invalid/oversized inputs fail safely.
- Merge preserves normal compositing, opacity, transformed placement and export eligibility; locked/hidden/incompatible merges are blocked safely; undo restores both layers.
- Two/three/four-finger taps invoke only the intended action once; navigation, ongoing-stroke cancellation and modal controls do not trigger history or paint.
- Brush preview mask equals actual brush mask for representative odd/even diameters including 1 px, zooms and rotations. Changing size/preview does not mutate pixels or undo history.
- Opening/closing layer/settings panels and entering/exiting immersive keeps a known document point at the same screen location wherever possible; no accidental drawing. Confirm icon accessibility and restoration in portrait/landscape.
- Run build, lint, relevant automated tests and emulator smoke checks; report real-phone ergonomics and memory checks separately. Do not claim handset testing that has not happened.

## 10. CLI handoff

Read this file, AGENTS.md and development.md before planning implementation. M2 v0.2.0-rc.1 is the working baseline; do not restart it. Implement B22–B31 only when authorized; retain the existing project-local agent configuration and defer B32 and M3. Inspect existing repository files and local Android toolchain first. Keep the prototype small and buildable; do not implement all milestones in a single pass. Treat explicit product requirements as constraints, technical choices and optional gestures as proposals.

Maintain a short development/status log with decisions, test results, known issues and next steps. Prefer small testable commits. Document APK build/install instructions. Distinguish automated checks from real-device manual testing. Do not silently expand scope or introduce smoothing, network services or generic painting features.

The owner and chat will handle product/design brainstorming; CLI should focus on implementation, testing and practical technical feedback. Raise substantive UX/architecture tradeoffs, but resolve routine engineering details independently.

**Success means a pleasant, precise digital tracing-paper experience — not a feature checklist.**
