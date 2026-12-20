# TRACERR — brainstorm and development brief

Updated: 2026-12-21
Status: M1, M2 and B22–B47 are implemented. v0.5.0-rc.2 (versionCode 9) includes the contiguous bucket tool with 0–20 px gap closure and drawing-layer reference selection. All 36 API 35 instrumentation tests passed. Physical-device testing of the new release is pending. Proposed B48–B53 workflow refinements are recorded in section 9f for the next authorized work.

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

## 2. Implemented requirements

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
- Clearly distinguish active layer, locked state and hidden state in a compact collapsible layer drawer. Thumbnails, names, eye and lock icons, opacity and simple ordering controls. Avoid groups, masks, blend modes and other general-purpose painting features. Normal Merge Down is implemented (B24); retain its lock, visibility and PNG inclusion safeguards. See section 9b.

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
- Canvas cropping must not resample pixels. Canvas extent changes should be explicit and undoable; define handling of clipped content before implementation. M2 retains out-of-canvas content and supports expanding bounds during the live editing session; preserve this behavior in memory. M3 project files deliberately store only the current canvas extents, so reopening does not recover pixels outside the saved crop.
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
- Two-finger tap undo, three-finger tap redo and four-finger tap interface toggle are implemented shortcuts (B25/B29). Preserve stroke cancellation and navigation; see section 9b for gesture arbitration. Retain visible undo/redo controls in Normal mode.
- Long-press temporary eyedropper is a proposed shortcut; avoid conflicts with ordinary drawing.
- Navigation does not enter drawing undo history.
- Handle single-to-multitouch transitions without an accidental line, stray dot, or jump when one finger lifts. Define how to commit/cancel an in-flight stroke and test it.

### Offset pencil

The user explicitly likes this idea. Provide optional finger-offset drawing so the finger does not cover the target pixel.

- Draw at a crosshair displaced from the touch position, rather than under the finger.
- Offset remains constant in screen space (dp), independent of zoom and rotation.
- Adjustable distance and direction, including zero. M1 defaults offset to off; an offset around 40 dp above the finger is a suggested starting point when enabled; validate on real hardware.
- Pencil and eraser share their configured drawing offset. The eyedropper uses the same screen-to-document coordinate mapping but gains an independently configurable distance and direction in B40.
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

B40 promotes the sampling choices to next-pass scope: exact 1 × 1 pixel, 3 × 3 or 5 × 5 pixel area averages for noisy photo colours, with an independently adjustable picker offset and a pixel-accurate sampling footprint. See section 9c for the agreed direction and proposed edge/alpha handling. Automatic return to Pencil is implemented in M2. A loupe must not change document pixels.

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

The implemented rc.2 GUI has icon-based Normal and Immersive modes, a fixed full-window canvas, overlay panels and direct drag adjustment of brush size. Refine Normal mode to use rounded top and bottom floating capsule toolbars (B38), with a dedicated document-level canvas tools menu (B39). No third workspace mode or movable/customizable toolbox. See sections 9b–9c. Prioritise actual use on a phone over a polished but cumbersome UI.

## 7. Project storage and export — simplified M3 design (agreed)

The owner wants conventional Save/Open, not a complete editing archive. This supersedes the earlier autosave, source-asset preservation and crash-recovery proposals. Prioritize this before further UI tweaks.

Editable project files must support reopening and continuing work with individually editable layers. Use a portable `.tracerr` file, internally a ZIP containing JSON and individual lossless PNG layers:

    portrait.tracerr
      project.json
      layers/
        001.png
        002.png
        003.png

### What to save

- Schema version, current canvas dimensions, layer identities/names/order, opacity, visibility, lock state, independent Include in PNG flags, active layer and the base-photo shortcut/sampling identity where present.
- Each layer's actual raster content within the current document bounds, including hidden and PNG-excluded layers. "Only what is visible on canvas" means the current canvas rectangle, NOT only layers currently enabled for display. Do not flatten the stack, bake display opacity into the saved source colors, or omit the hidden base photograph.
- Bake current committed layer placements/transforms onto the saved document grid with the existing nearest-neighbour rendering rules; clip to the current canvas. Use the existing pixel mapping and preserve the current appearance and per-layer transparency. Store document-aligned layer pixels or losslessly equivalent bounded PNGs plus offsets; no need for full-size transparent allocations for every sparse layer. Normalize coordinates consistently and adjust viewport metadata as necessary.
- Lightweight workspace state: viewport zoom, rotation and position, active layer/tool, current drawing color. Restore a safe view if screen dimensions have changed. Retain existing brush-size and app preferences.
- Preserve source-layer sampling behavior as far as possible within the saved raster grid. Baking transformed photo layers may change their original source sampling resolution; do not claim source preservation beyond the saved snapshot.

Do NOT save undo/redo history, older versions, original full-resolution uncropped photos, off-canvas retained pixels, pre-transform source copies, temporary previews, gesture state or extra recovery archives. Live editing can keep its existing undo and reversible crop behavior; saving should not destructively rewrite the in-memory document or clear live history. Reopened projects begin a fresh undo/redo history and cannot recover content outside the saved canvas.

### Save/open behavior

- First Save: Android system document picker to choose filename/destination; associate the resulting document URI with the project.
- Subsequent Save: silently overwrite the same project file, without repeating filename/confirmation prompts. Save As creates a new project file.
- Open accepts a supported photo (new unsaved project) or a .tracerr file (restore editable layer stack and workspace; do not treat it as a photo).
- When quitting or replacing a dirty document, offer Save / Don't save / Cancel. Successful save permits the intended action; cancelled or failed save does not discard the current document. Clean documents need no redundant prompt. Track unsaved changes from actual document edits; temporary previews and ordinary navigation need not mark the artwork dirty. Android Back first dismisses overlays/edit previews or restores immersive controls as before.
- Use Android's Storage Access Framework and retain URI permission where applicable. Prepare the complete replacement before overwriting the existing document; use atomic replacement when the provider supports it, otherwise use its supported overwrite flow and report failures. No elaborate recovery infrastructure.
- Validate basic ZIP/JSON structure, schema, dimensions, required layers and allocation limits before replacing the open document. Reject malformed or oversized projects safely. Keep I/O responsive and prevent contradictory edits while saving/loading. Show useful failure messages, never claim success on a failed write.

### Export remains separate

1. Transparent PNG: visible layers marked Include in PNG, current document dimensions/orientation, base photo excluded by default. This already works in M2; preserve it.
2. White background PNG and separate-layer ZIP export are optional future conveniences, not part of the next pass.

Project Save is editable persistence, not flattened PNG export. Neither saving nor exporting should alter the artwork. No continuous autosave, project gallery, recent-files manager, database, versioning, cloud or elaborate crash-recovery system in M3.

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

### M2 refinement pass — editing ergonomics and canvas-first GUI (implemented)

B22–B31 implemented in v0.2.0-rc.2, with 15 passing emulator instrumentation tests reported in development.md. Real-phone feedback and the owner’s colour-control request motivate B36–B42. B32 as a separate movable toolbox remains deferred, superseded for current purposes by the fixed floating capsules in B38.

### M3 — simple persistence, then targeted GUI fixes

M3 implemented B33–B35 (manual save/load, workspace restore and empty-canvas Open) first and verified saving/reopening before B36–B42 (lock glyphs, clipped settings overlay, floating capsule bars, direct access to canvas tools, eyedropper offset and area sampling, recognizable Settings icon, and colour presets and custom colours). No continuous autosave, recovery browser, full-history persistence or other deferred features. See sections 7 and 9c.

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
| B04–B05 | Area-average sampling; automatic return to pencil | Average sampling now in scope under B40; return to Pencil implemented |
| B06–B07 | Canvas crop; base photo move/resize/rotation | Implemented in M2; refine in B22 |
| B08–B10 | Non-destructive transforms/crop; exact dimensions/aspect ratios; transform all layers together | M2 placement metadata and retained crop pixels; exact resizing B23; general group transform deferred |
| B11–B16 | Multiple drawing layers; visibility; opacity; ordering; selection; add/delete/clear | M2 layer-system baseline; see development.md |
| B17–B19 | Unified ordinary layer model; lock/unlock; configurable photo import defaults | Implemented in M2 |
| B20 | Additional images imported as layers | Proposed |
| B21 | Export inclusion independent of lock | Implemented: Include in PNG flag |

Retain M1 and M2 pixel-integrity and gesture regression checks. Verify that preview-only actions create no marks, the picker loupe and actual sample agree at different zoom/rotation/offset settings, lock prevents all destructive layer edits but permits sampling and opacity/visibility/reordering, layer stacking and alpha compositing work, crop/export dimensions match, and transforms/crop are undoable. Verify import defaults and the agreed photo-exclusion workflow. Report physical-device checks separately from emulator tests.

## 9b. Historical post-M2 refinement backlog (implemented in rc.2, 2026-12-05)

| ID | Feature | Scope |
| --- | --- | --- |
| B22 | Eight directional crop handles | Implemented |
| B23 | Exact pixel resizing, free or proportional | Implemented |
| B24 | Normal Merge Down | Implemented |
| B25 | Two-finger undo, three-finger redo | Implemented |
| B26 | Icons instead of toolbar text | Implemented |
| B27 | Live pixel-perfect pencil/eraser size preview | Implemented |
| B28 | Immersive fullscreen drawing mode | Implemented |
| B29 | Four-finger interface toggle | Implemented |
| B30 | Context-sensitive controls and overlay panels | Implemented |
| B31 | Direct drag adjustment of brush diameter | Core |
| B32 | Compact floating toolbox | Deferred; fixed capsules now B38 |

### B22 — Crop handles

Replace cumbersome crop controls with eight draggable anchors on the crop rectangle.

- Four corner handles change both document X and Y bounds. Left/right midpoint handles change X only; top/bottom midpoints change Y only. The opposite edge(s) remain stationary.
- Dragging inside the rectangle moves it without changing dimensions; dragging outside navigates the viewport. Keep two-finger navigation available without changing the crop.
- Anchors and generous invisible touch targets stay usable in screen space regardless of zoom. Use the inverse viewport transform so the constraints refer to document axes, even on a rotated canvas.
- Display resulting integer pixel dimensions while dragging. Dim the excluded area. Prevent invalid/zero-sized bounds and accidental strokes.
- Apply/cancel explicitly; one undo step on apply. Cropping changes document bounds only, not resolution or stored layer pixels. Preserve M2's retained out-of-canvas pixels and Bounds recovery within the live session; saved M3 snapshots omit out-of-canvas pixels.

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
- B32 compact movable toolbox is deferred. Keep Normal and Immersive only; Normal gains fixed rounded capsule overlays in B38. No elaborate draggable/customizable workspace.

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

## 9c. Historical M3 backlog — implemented in v0.3.0-rc.1/rc.2

| ID | Feature | Priority |
| --- | --- | --- |
| B33 | Simple editable project save/load, overwrite, Save As, unsaved warning | First |
| B34 | Restore lightweight workspace state | First |
| B35 | Tap empty canvas to open photo/project | First |
| B36 | Clearly different locked/unlocked glyphs | GUI fix |
| B37 | Settings/panels constrained to viewport with scrolling | GUI bug |
| B38 | Fixed floating rounded capsule toolbars, top and bottom | GUI refinement |
| B39 | Dedicated canvas tools icon/menu | GUI refinement |
| B40 | Independent eyedropper offset and exact/area sampling cursor | Tool refinement |
| B41 | Recognizable cogwheel Settings glyph | GUI fix |
| B42 | Colour presets, editable swatches and simple custom colour selection | Tool refinement |

### B33–B35 — Persistence and empty canvas

Implement section 7 before the other refinements. The owner explicitly prefers a lightweight current-canvas snapshot rather than preserving original uncropped assets or history.

When no document is loaded, the entire empty canvas is an Open target: one normal tap launches the Android picker for photos and .tracerr projects. Show a subtle centered folder glyph and "Tap to open" hint. Cancel returns to the empty canvas. Do not launch repeatedly from a single touch sequence or intercept existing toolbar/overlay controls. Once a document is loaded, restore normal drawing and navigation. No new welcome/gallery screen.

Make Open, Save, Save As and PNG Export easily discoverable without overcrowding the top toolbar; a conventional file menu is acceptable. Save first; then continue GUI refinements. Preserve project data and current editing behavior across those refinements.

### B36 — Distinguishable lock and unlock glyphs

Handset observation: the current lock/unlock glyphs differ by too little at toolbar size. Use strongly different silhouettes, not a one-pixel shackle shift.

- Locked: closed shackle, solid body, existing amber accent.
- Unlocked: visibly swung-open/angled shackle (or similarly unambiguous opening), outline body, neutral color.
- Both states must be identifiable without color, at the actual small on-device size. Retain touch-target size, accessible labels and current lock rules. No change to export eligibility.

### B37 — Overlay viewport clipping (bug)

On the owner's Pixel, Settings extends below the usable viewport and cuts off new-photo defaults. Constrain overlays to the available safe screen area, including Android system bars/cutouts.

- Settings header and Close button remain visible; settings body scrolls vertically when needed.
- Adapt maximum height and width to portrait, landscape, immersive and keyboard/inset changes. Apply the same safe-bounds principle to Layers, menus and other expandable overlays. Ensure every control is reachable.
- Consume panel/scroll touches so they do not draw on or move the artwork. Opening/closing panels must not reposition the canvas.
- Preserve Android Back dismissal behavior. Verify actual handset-sized portrait and landscape layouts, not just unconstrained emulator dimensions.

### B38 — Floating capsule toolbars

The current edge-to-edge canvas already extends behind the top bar under the camera/status stripe. The owner likes this direction and wants both upper and lower toolbars to become rounded floating capsules.

- Fixed, horizontally centered upper/lower toolbars with small side margins, fully rounded ends, nearly opaque charcoal background, existing monochrome glyphs and amber active-tool accent.
- Canvas extends under and around the capsules. No unexpected refit, pan, zoom or rotation when controls change. Keep control surfaces legible on light and dark artwork and keep system status/navigation indicators readable.
- Respect safe insets/camera cutout, portrait and landscape. Do not shrink touch targets merely to fit more icons; group less-frequent file/document actions into menus as needed.
- Continue Normal (now floating capsules) and Immersive (hidden toolbars, reliable restore) only. Four-finger toggle and existing shortcuts remain. No draggable/customizable palette or third Compact mode.

### B39 — Direct access to canvas operations

Add a conventional crop/canvas-tools glyph to the upper document toolbar. Tapping it opens a compact accessible menu with:

- Crop canvas — existing draggable crop UI.
- Resize image — existing free/width-driven/height-driven document pixel resize.
- Canvas bounds — exact bounds/recover clipped content still available in the current session.

Keep individual layer transformations in Layers. Do not duplicate the implementations, add redundant permanent buttons for all three actions or bury document operations in layer management. Popup must fit the available screen and not move the artwork or pass touches to it. Saved/reopened projects cannot recover previously discarded outside-canvas content.

### B40 — Independent eyedropper offset and precise/area sampling

The owner requests a dedicated offset for the eyedropper and a visible, precise sampling cursor. This also promotes previously deferred B04 area averaging into the current pass.

- Independently adjustable picker offset distance and direction, including zero; persist as app preferences. Do not silently change pencil/eraser offset settings. Reuse the existing inverse viewport and layer-coordinate mapping; the offset remains in screen space regardless of zoom or rotation.
- Offer exact 1 × 1 pixel sampling and 3 × 3 / 5 × 5 pixel area averages. Default to exact sampling. Provide a compact, discoverable control for sampling size alongside the existing source selection.
- The on-canvas cursor and live nearest-neighbour loupe must outline/highlight precisely the pixel or pixel region being sampled, including at high zoom, arbitrary view rotation and transformed layer placement. Use the same sampling coordinates for cursor, loupe, live color swatch and committed result.
- Preserve the existing source modes (base photo, active layer, visible composite). Source-layer sampling ignores display opacity, lock and visibility. Composite mode respects normal visible compositing.
- For transformed source layers, make the sampling grid explicit and keep preview and result consistent. Define averaging and alpha/edge behavior rather than silently inventing pixels. Suggested simple policy: average valid in-bounds nontransparent samples weighted by their alpha; if no valid samples exist, do not replace the selected color. Document the actual policy and test it.
- Confirm on release and return to Pencil as before. Cancel/multitouch/navigation must not inadvertently pick a color or paint. Neither preview nor sampling creates an artwork edit or undo entry. Avoid introducing other picker modes or unrelated color tools.

### B41 — Recognizable Settings icon

The present radial-spoke glyph resembles a sun/brightness control rather than Settings. Replace it with a conventional cogwheel with unmistakable broad gear teeth and a hollow center, using the existing monochrome icon family. Check readability at actual toolbar size. Retain its existing action, touch target and accessible Settings label; do not change the underlying settings behavior.

### B42 — Colour presets and custom colours

Make the current drawing-colour swatch an entry point to a compact colour panel.

- Provide a small set of common opaque sRGB presets, including black, white, greys and basic colours. Tap a swatch to select it.
- Allow each preset slot to be overridden with a custom colour. Keep the override in app preferences so frequently used colours remain available across projects.
- Offer a simple custom colour picker with a hue control, saturation/value selection and a live swatch. Allow exact RGB hex entry for known colours. Apply or cancel without altering artwork.
- Keep the active drawing colour synchronized with the pencil preview and eyedropper. Selecting or sampling a colour changes the current colour without creating an undo entry or recolouring existing pixels.
- Save and restore the active drawing colour with the editable project (section 7). Keep preset overrides reusable across projects. Use the existing overlay approach so opening the colour panel preserves the viewport and consumes its own touches.

### M3 acceptance and regression checks

Retain all 15 rc.2 instrumentation tests and relevant M1/M2 behavior. Add focused checks for:

- First Save, same-file silent overwrite, Save As and reopening through the Android document picker; reopen both a photo and an editable .tracerr file. Verify the correct project URI is used and PNG export remains independent.
- Round trip current canvas bounds and pixel content (including transparency, clipped/transformed layers), layer order/names/opacity/visibility/locks/PNG inclusion, hidden base-photo identity, active layer/tool/color and workspace. Compare rendered canvas and PNG exports before/after save/reopen, with raster precision accounted for. Confirm no off-canvas pixels, source backups or old history are serialized. Live save does not discard current in-memory history. Reopen begins clean history.
- Save/Don't save/Cancel when replacing or exiting a dirty document, failed or cancelled save/open retains existing artwork, malformed/oversized project handling and memory limits.
- Empty-canvas tap opens once; cancellation remains empty; document-loaded touches still draw normally.
- Lock glyphs visibly differ at real toolbar size without relying on color.
- Settings and Layers remain within safe viewport and all controls are reachable by scroll in both orientations. No touches leak to the artwork; header Close and Back work.
- Top/bottom floating capsules and canvas-tools popup respect insets, maintain useful touch targets and preserve a known canvas point's screen position when toggled. Crop/resize/bounds route to the existing operations.
- Picker offset remains independent of the drawing offset; verify exact and area samples against known test pixels, including edges, alpha, locked/hidden source layers and composite mode. Confirm cursor and loupe match the sampled footprint at different zooms, angles and layer transforms; no unwanted selection on cancel or navigation.
- The Settings glyph reads as a gear, not a sun, at handset toolbar size; preserves existing settings access.
- Pick a preset, choose an arbitrary custom colour, enter an exact hex value and override a preset slot. Verify cancellation, persistence of custom presets, restoration of the active project colour, and exact opaque pencil output. Confirm the colour panel preserves the artwork position and creates no undo entry.
- Run build, lint, relevant automated tests and emulator smoke checks; clearly distinguish actual device tests from pending handset checks. Publish a tested APK only when the next pass is authorized.

## 9d. Post-M3 handset feedback — B43–B46 (implemented in v0.4.0-rc.1)

Baseline: v0.3.0-rc.2 (versionCode 5), 22 passing API 35 instrumentation tests, latest reliability release commit `996fb75`. The owner has now supplied Pixel screenshots and practical feedback. This is a targeted usability pass, not an expansion into a general painting app.

| ID | Feature | Priority |
| --- | --- | --- |
| B43 | Visually consistent, compact menus and panels; essential controls without scrolling | GUI refinement |
| B44 | More precise and recognizable eyedropper cursor | Tool refinement |
| B45 | Intelligent photo-derived drawing palette | Workflow refinement |
| B46 | Fill an empty layer with a solid colour; opaque PNG option through layers | Layer operation |

### B43 — Compact, polished menus and panels

The owner likes the new floating capsule toolbars, but the existing rectangular system-looking menus, dialogs and layer/settings/colour panels look rough beside them. Pixel screenshots show oversized grey buttons, a clipped Add layer action, a long settings scroll body, a colour panel whose Value and Apply controls are below the fold, and a bulky single-column Canvas bounds dialog. Avoid solving this by merely adding another scrollbar.

- Carry the capsule interface's visual language throughout: charcoal surfaces, rounded corners, amber for active/selected states, consistent monochrome glyphs, compact spacing and legible labels. Prefer rounded anchored menus, with familiar icons alongside short labels where useful; replace generic grey full-width buttons.
- Give panels more safe vertical space when necessary, while leaving artwork visible where practical. Preserve the current canvas transform and screen anchor on opening, closing and switching panels; continue consuming panel touches.
- Layers: compact thumbnail/name rows with unambiguous eye visibility and lock glyphs; visually distinguish the selected layer. Keep Add layer, selected-layer opacity, PNG inclusion and frequent actions accessible without scrolling. Use compact icon actions (up/down, transform, fill, merge, clear/delete as appropriate), and retain rename and less frequent actions through context controls. When the stack is long, scroll the actual layer list rather than hiding essential actions below it. Keep all existing lock, merge and export safeguards.
- Settings: group related controls (Drawing, Eyedropper, Gestures, New Photo Defaults) into compact sections or tabs; avoid oversized direction buttons. Preserve all current settings and their saved values.
- Colour: show the readily accessible swatches first; reveal custom HSV and RGB hex controls only when requested. Keep Apply/Cancel accessible for custom colour editing and retain preset overrides.
- Canvas bounds and resize: compact paired numeric fields where appropriate (left/top, width/height); retain exact integer inputs, validation, aspect-ratio controls and preview/apply/cancel. Check keyboard insets and landscape.
- Aim to eliminate scrolling for common tasks on the owner's phone, not by shrinking touch targets or text. Allow safe scrolling for long lists, small screens and keyboard/landscape constraints. Keep headers/close and essential actions reachable. Retain accessibility descriptions, Back behavior and existing toolbar/immersive modes. No movable toolbox, artificial decorative text or unnecessary animations.

### B44 — Recognizable, precise eyedropper cursor

The owner's screenshot shows the current on-canvas sampling square is very small; the exact and area modes need clearly distinguishable cursors. Use a recognizable eyedropper glyph with its tip identifying the active sampling point/region.

- The glyph remains a readable, fixed screen size at any canvas zoom. Its tip points precisely to the sampling location without covering the target; use contrasting dark/light outlines or equivalent contrast assistance on light and dark photographs.
- Visibly differentiate 1 × 1, 3 × 3 and 5 × 5 with the corresponding footprint, not a misleading fixed-size area. Outline the actual sampled pixel/region on the mapped grid (including viewport rotation and transformed source layers); if a minimum-size locator is needed when the region is subpixel on screen, distinguish that locator from the true footprint.
- Retain the pixelated magnified loupe, live colour and independent picker offset. Loupe, icon tip, sample footprint and committed result must agree. Preserve source semantics and alpha-weighted averaging from B40; no changes to artwork/history or selection on cancelled/multitouch gestures. Confirm on release and return to Pencil.

### B45 — Photo-derived palette

Offer an automatically suggested tracing palette from the actual base photo, in addition to the existing reusable personal presets and arbitrary colour selection. The goal is useful flat representative drawing colours, not automatic tracing, colour reduction of the artwork or image modification.

- Suggested initial layout: ten swatches, with permanent pure black and pure white and up to eight representative colours from the base photo. Ignore display opacity and white preview, lock, visibility and export inclusion; use the source colour data corresponding to the current photo/canvas region rather than the washed-out tracing display or drawing layers.
- Choose meaningful colour clusters/peaks, avoid near duplicates, balance population with colour diversity and useful dark/mid/light shades; avoid forcing unrelated colours into a monochrome/low-diversity image. If quantization yields an averaged colour, prefer the nearest actual source pixel as the final swatch (black/white are intentional exceptions). Ignore fully transparent and out-of-canvas samples. Define a deterministic fallback if the photo is missing or has few usable colours.
- Technical option: [AndroidX Palette](https://developer.android.com/reference/androidx/palette/graphics/Palette) extracts representative prominent colour swatches; evaluate its filters and output against this objective or use a small bounded histogram/quantizer if simpler. Preserve accurate sample colours and existing lightweight architecture. Do not introduce AI, networking or a heavy library. Use bounded sampled data/background work; avoid full-size duplicate rasters, blocking UI or recomputing on every view change. Document the actual extraction method and limits.
- Generate on photo import (and project reopen when a base photo exists); offer explicit regenerate after crop/placement changes. Do not continually reorder swatches during navigation/editing or silently change the chosen drawing colour. Cache as appropriate; keep personal presets/overrides separate and unchanged. No new project history entries or changes to artwork from selecting/generating colours.

### B46 — Solid fill on an empty layer

Add a clearly accessible Fill layer action (e.g. paint-bucket icon in Layers), using the current drawing colour. This is a whole-current-canvas rectangular raster fill for an empty, unlocked selected layer, not a contiguous-region flood fill.

- Enable on empty editable layers only for this pass; keep nonempty/locked layers protected and explain why the action is unavailable. Create a solid opaque sRGB pixel fill over the exact current document bounds, including when the selected empty layer previously had placement metadata. Normal layer opacity, visibility, ordering and PNG inclusion remain independent; do not modify another layer, the photo or the canvas.
- Use an ordinary raster layer. Respect allocation limits, preserve off-canvas data rules, and make the operation one undo/redo step, including restoration of the previous empty layer and placement metadata. Save/reopen and merge behavior must remain normal.
- Typical workflow: add an empty layer, choose white (or any other colour), fill, move it below the tracing layers, keep it visible at 100% opacity and included in PNG, and keep the reference photo excluded. Export then has a solid background. Hiding/excluding the fill restores transparency without editing the drawing.
- Rename the file menu action from "Export transparent PNG" to "Export PNG". Keep existing lossless RGBA export semantics; alpha comes from the visible included layer composition. No separate forced-background export mode, flood-fill tool, gradients or blend modes.

### Next-pass acceptance checks

Retain all 22 v0.3.0-rc.2 tests, M1–M3 pixel integrity, project save/load reliability, ongoing-stroke cancellation and gesture behavior. Add focused checks for:

- Compact panels and popups on handset-sized portrait/landscape, including keyboard/insets; important controls reachable without unnecessary scrolling, long layer lists safe, no panel touch leakage or viewport jumps. Inspect visual consistency at actual handset scale.
- Eyedropper glyph and actual 1/3/5-pixel sample region at low/high zoom, rotated/offset and transformed source grids; loupe and result agree, cancellation remains safe.
- Palette extraction with varied photographs, monochrome/low-colour images, transparent pixels, crops and missing/hidden/low-opacity photo; black/white always available, representative source colours, stable results, separate unchanged personal presets, no drawing edits/history, acceptable memory and latency.
- Fill exact current bounds, opaque source pixels, arbitrary selected colour, safe lock/nonempty/memory handling, undo/redo and project round trip; transparent PNG without included fill and opaque PNG with visible included 100% fill, preserving all other pixels.
- Build, lint, automated tests and emulator smoke checks; clearly distinguish emulator and actual handset findings. Publish a tested APK when the owner authorizes implementation.

## 9e. Brush ranges and potential contiguous fill

- Owner requested a maximum drawing/eyedropper offset of 200 dp and independent
  pencil/eraser diameters from 1 to 200 document pixels. Preserve exact raster
  and preview geometry, zero offset, and existing saved settings.
- B47 bucket/flood fill with configurable gap closure (authorized following the discussion).
  Current B46 fills an entire empty layer. A contiguous bucket should fill
  the region connected to a tapped pixel in document coordinates, with an
  undoable opaque colour edit and the usual lock and memory safeguards.
- Straightforward first version: iterative scanline flood fill, four-connected
  by default, exact RGB/alpha matching on the selected layer. A separate
  boundary-source choice could use visible drawing layers for filling on a
  different layer, with the base photograph excluded by default. Define
  tolerance and transparent boundary behavior before implementation.
- Gap closure is the harder part. Propose a document-pixel setting (0 = exact
  open/closed boundaries), with a small adjustable range for the maximum
  intended gap, e.g. 0–20 px as a starting point. Generate a temporary binary barrier mask from the chosen line
  art and close small breaks with bounded morphological closing or nearby-endpoint
  bridging; flood the remaining connected region, then apply the fill to the
  editable target only. The mask itself must never modify the line art.
  Morphological closing may also block legitimate narrow channels, so define
  how the setting maps to maximum gap size and test diagonal breaks,
  intersections, cropped edges, transparency and accidental leakage.
- Complexity: exact-color scanline filling is a moderate raster feature
  compatible with existing tile history. Gap closure, cross-layer reference
  sampling and a responsive preview/cancel flow require a separate engineering
  pass, especially for large photos and memory limits. Retain a bounded
  working mask, compute off the UI thread and commit one history edit only
  after successful completion. The owner subsequently authorized implementation.

### B47 implementation decisions (v0.5.0-rc.1)

- Dedicated bucket tool samples a document pixel on single-finger release
  with the drawing offset. The settings panel offers Selected layer (exact
  RGBA with transparent pixels equivalent, ignoring display opacity) and
  Visible drawing layers (normal compositing, including visible locked
  drawing layers and excluding the base-photo identity). The selected
  visible unlocked layer receives the opaque fill. Four-connected scanline
  traversal leaves other pixels and other layers intact.
- Gap closure is an app preference from 0–20 document px. Drag the toolbar
  Gap readout horizontally (one pixel per 5 dp), or tap it for settings.
  Cancelled drags restore the prior setting; release remembers the adjusted value. For g > 0, open
  the matching-region mask with a reflected (g+1)-pixel square filter,
  equivalent to closing the binary barrier mask. A straight gap of width
  g can close; diagonal and irregular geometry is approximate. The
  original nonmatching pixels are always protected. A too-large setting
  can block legitimate narrow channels or exclude the seed; use a smaller
  setting or undo and retry.
- Computation runs on the existing I/O executor with cancellable delayed
  progress. A prepared raster is installed on the UI thread only if the
  document, bounds, selected editable layer and revision still match. One
  undo restores the previous raster and placement. The app retains crop,
  off-canvas data, transforms, layer metadata and project compatibility.
  It bounds working memory and dynamically grows the scanline stack within
  the available allocation budget. Whole-layer fill remains available.
- Cursor preview shows the seed; a full region preview and adjustable colour
  tolerance remain future interaction options. Large or very complex fills
  may fail safely under the current allocation limit.

## 9f. Usability pass — B48–B53 (2026-12-21)

B48–B52 implemented in v0.6.0-rc.1. Owner handset feedback was positive, with a request to reduce pixel-grid coverage and zoom cost addressed in v0.6.0-rc.2. B53 remains deferred by the owner. See development.md for implementation choices and validation.

Baseline: v0.5.0-rc.2, versionCode 9, all 36 API 35 instrumentation tests passing. The owner agreed to record the following usability ideas after reviewing established mobile drawing apps. Physical handset feedback still takes precedence; this is a focused refinement of manual tracing, not a general-purpose painting roadmap.

| ID | Feature | Priority |
| --- | --- | --- |
| B48 | Recent colours and quick previous-colour swap | First / workflow |
| B49 | Live contiguous bucket region preview | High / workflow |
| B50 | Momentary full-opacity original-photo comparison | First / tracing |
| B51 | Layer solo inspection and duplication | First / layers |
| B52 | Optional high-zoom pixel grid | Small precision refinement |
| B53 | Basic hard-edged pixel selection | Separate larger pass |

### B48 — Recent colours and quick previous-colour swap

- Keep a compact recent-colours row (suggested eight distinct opaque sRGB colours), independent of both the persistent editable personal presets and automatically generated photo palette. Record meaningful applied/used colours, not transient HSV/hex previews or every sample while an eyedropper drag is in progress; maintain a stable most-recent-first order and avoid duplicates. Prefer app-local preferences for this lightweight history.
- Tap a recent swatch to choose it. Long-press the active colour swatch in the drawing toolbar to alternate between the current and previous distinct committed drawing colour. Make this a discoverable shortcut without repurposing personal-preset long-press overrides. Ordinary tap continues to open the colour panel.
- Keep the pencil, bucket, brush preview, picker and toolbar colour synchronized. A colour change or swap never changes existing artwork or creates a document undo entry. Preserve project active-colour restoration; no full colour-history serialization required.
- Inspiration: [Procreate Pocket colour interface](https://help.procreate.com/pocket/handbook/colors/colors-interface) has recent colours and a previous-colour shortcut. Borrow the interaction principle, not its interface.

### B49 — Exact live bucket fill preview

The current B47 seed locator shows where the bucket will start but not the complete connected region. With adjustable virtual gap closure, it is particularly helpful to see whether a line-art gap will leak before committing.

- During bucket touch/drag, show a non-destructive preview of the actual region that would be changed by the current colour, seed, boundary source and 0–20 px gap setting. Use the same four-connected region computation, virtual gap closure, protected pixels, target eligibility and document-coordinate/offset mapping as the committed operation. Clearly distinguish the preview from painted pixels.
- Reuse the existing cancellable I/O work and bounded allocations; debounce or coalesce changing seeds and avoid redundant full-raster work or blocking touch/navigation. Keep old results from flashing over the new seed, source, colour, revision or bounds. Show unobtrusive working feedback if needed; never present an approximation as exact.
- Release commits the same latest valid region as one undoable fill. If the matching preview is still computing, freeze the release seed and complete the existing cancellable fill path rather than committing a stale preview. Cancellation, second-finger navigation, inappropriate target/lock state changes or failed allocation must discard the preview; preserve the existing ongoing-stroke cancellation and no-accidental-edit gesture rules.
- For very large/complex documents, fail safely or fall back to the existing seed-only release-to-fill path with honest feedback if a full live preview cannot fit the memory/latency budget. Preserve exact results, undo/redo, transformed/cropped retention and source selection.
- Existing horizontal Gap drag, range, entire-empty-layer Fill, and release-to-fill behaviour remain. Continuous filling and colour-tolerance/expansion controls are interesting comparative ideas, not authorized additions for this pass.
- Inspiration: [ibisPaint bucket settings](https://ibispaint.com/lecture/index.jsp?no=82) and [Infinite Painter fill tools](https://www.infinitestudio.art/painter/help/fill/fill.html) demonstrate the importance of gap handling and layer references; TRACERR already implements these in its own simpler approach.

### B50 — Momentary original-photo comparison

A tracing-specific shortcut: tap the existing photo/reference shortcut for its existing visibility action; hold it to temporarily inspect only the base photo at full source opacity, with drawing layers suppressed. Release restores exactly the preceding tracing display.

- Use a temporary render-only view state, not edits to layer visibility, opacity, lock, PNG inclusion or selection. Preserve the viewport center, scale, rotation and placement transforms (the original reference remains aligned with the current canvas). The preview creates no undo entry, dirty state, persisted override or export change.
- Finish comparison on release, cancelled touch, Back, switching documents, app pause or other interrupted interaction. Do not let the initial touch trigger the ordinary tap toggle as well. Suppress canvas editing while inspecting, retain accessible/discoverable controls, and handle a missing base photo gracefully.
- No duplicate reference bitmap or general split-screen/reference-window feature is required.

### B51 — Layer solo inspection and duplication

- Preserve normal eye-icon tap for persistent show/hide. A long-press on a layer's visibility icon temporarily isolates that layer for inspection; repeating the gesture exits solo and restores the exact prior display. Switching solo target is allowed. Make solo unmistakable (e.g. an accented eye indicator and clear exit action).
- Prefer a temporary view-only inspection filter rather than changing stored visibility flags or output. While inspecting, clearly prevent inadvertent edit/export confusion: either leave solo before an edit or export, or consistently distinguish the inspection view from the actual document. Never export a temporary isolated composite by accident. Restore on document change, dismissal/interruption or explicit exit as appropriate. No extra history entries for inspection. Retain base-photo comparison and existing lock/visibility rules.
- Provide Duplicate layer in the layer context actions. Copy the selected layer's pixel data and placement into an independent ordinary layer directly above it, select the duplicate and name it clearly. Preserve relevant opacity, visibility and export flags; define lock inheritance explicitly (suggest retaining the source lock). Only the original base-photo identity keeps the reference shortcut. Keep layers independent after edits, respect retained off-canvas data and allocation limits, and undo/redo duplication in one step. Do not overwrite source pixels or implicitly export an excluded reference.
- Inspiration: [Procreate Pocket layer organization](https://help.procreate.com/pocket/handbook/4.0/layers/layers-organize) and its layer visibility isolation shortcut. Use TRACERR's existing compact layer panel, not a replica.

### B52 — Optional pixel grid

- Offer a simple toggle in the existing settings or canvas controls for a document-pixel grid, visible automatically only at sufficiently high zoom. Initial 10 screen-pixel threshold was too low on the owner’s phone; raise to 24 and temporarily suspend rendering while navigating with multiple fingers. Default to off.
- Grid follows exact document pixel boundaries through pan, zoom and free viewport rotation. Use a subtle contrasting, screen-thickness line treatment that stays readable over the photo and ink without hiding the actual binary brush/eraser pixels. Render only the visible relevant range; no full-document bitmap or expensive low-zoom rendering.
- Pure viewport aid: never included in picker sampling, layer pixels, history, PNG export or project snapshot. It must not shift or resample the artwork, affect hit-testing, or conflict with picker/loupe and crop handles. Keep it distinct from the checkerboard.

### B53 — Basic rectangular/freehand selection (separate larger pass)

The next possible major capability, to be planned after the small workflow refinements have been tested. The owner agreed to record it, but do not bundle it automatically into the first usability release.

- Minimal rectangle and freehand lasso selection on the current document pixel grid, with a binary mask and visible selection boundary. No feathering, curve correction, magic wand, gradients, new blend modes or vector artwork. Selection is a tool state rather than a new layer or image edit.
- Core operations: move the selected pixels by whole document-pixel offsets, copy selected pixels to a new ordinary layer, clear selected pixels, deselect/cancel. Keep the current-layer scope; respect lock/visibility, alpha, canvas bounds, retained data and safe allocation limits. If transformed raster placement must be baked for an operation, use the established nearest-neighbour semantics.
- Use an explicit preview/apply/cancel for moving a selection. Cancel without pixel changes. A committed operation should have one exact undo/redo entry, restoring previous raster and metadata. Document how transparent pixels and overlapping moves are handled; no silent loss or blending surprises. Preserve all current gestures and avoid turning navigation into selection or paint.
- Keep the UI compact: context controls shown only when a selection is active, no extra permanent modes beyond what the tool needs. Plan interaction and tests before coding; the complexity of masked moves and touch arbitration warrants a bounded separate milestone.

### Acceptance and sequencing

- Retain all 36 v0.5.0-rc.2 instrumentation tests and the verified M1–M3/B43–B47 behavior.
- Suggested order: B48, B50, B51, then B49 and B52; test small increments. A responsive exact bucket preview is the more substantial item. Keep B53 as a later explicitly authorized pass rather than stretching the usability release.
- Test recent-colour uniqueness, preview cancellation and previous-colour swaps without art edits, current tool switching and personal/project colour preservation.
- Test momentary original-photo preview and solo restoration on all exit/cancel paths, without changing metadata, export, history or known viewport point; independent layer duplication with undo/redo and save/reopen.
- Test bucket preview masks against committed pixels (gap zero and nonzero, exact/reference composites, transformed/cropped targets, zoom/rotation/offset); ensure stale/cancelled previews cannot commit, multi-touch remains safe and large/complex fills stay within memory/latency limits.
- Test pixel-grid alignment at high zoom and rotation, threshold, no grid in picker/export and unchanged artwork. Build, lint, run automated and emulator UI tests, and document actual handset observations separately.
- No new major painting scope, continuous autosave, movable toolbox or full-history persistence.

## 10. CLI handoff

Read this file, AGENTS.md and development.md before planning implementation. v0.6.0-rc.2 implements B48–B52 in section 9f. Retain all B22–B52 functionality. B53 selection is a separate larger proposal deferred until explicitly authorized. Follow the established project-local Tokebako orchestration workflow and agent configuration; prefer direct work for routine tasks. Defer a movable toolbox, continuous autosave and all other unrequested features. Inspect existing repository files and local Android toolchain first. Keep the prototype small and buildable; do not implement all milestones in a single pass. Treat explicit product requirements as constraints, technical choices and optional gestures as proposals.

Maintain a short development/status log with decisions, test results, known issues and next steps. Prefer small testable commits. Document APK build/install instructions. Distinguish automated checks from real-device manual testing. Do not silently expand scope or introduce smoothing, network services or generic painting features.

The owner and chat will handle product/design brainstorming; CLI should focus on implementation, testing and practical technical feedback. Raise substantive UX/architecture tradeoffs, but resolve routine engineering details independently.

**Success means a pleasant, precise digital tracing-paper experience — not a feature checklist.**
