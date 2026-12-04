# TRACERR — brainstorm and development brief

Date: 2026-12-04
Status: M1 implemented and initially tried on the owner's Pixel; this brief now incorporates hands-on feedback and the agreed M2 design direction. Implementation is not authorized merely by recording ideas here. Proposed interactions remain open until agreed.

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
- Clearly distinguish active layer, locked state and hidden state in a compact collapsible layer drawer. Thumbnails, names, eye and lock icons, opacity and simple ordering controls. Avoid groups, masks, blend modes and other general-purpose painting features. Merge is deferred.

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

Locking must be independent of export inclusion. A finished drawing layer may be locked and still exported. Preserve the M1 workflow of exporting the tracing without its base photo; the final UI/policy for independent export inclusion is still open (explicit per-layer export flag versus visible layers after hiding the base). Do not silently export the base photo or exclude a finished locked drawing because of lock state. Resolve this UX before changing M1 export behaviour.

Typical use: import photo, automatically get a faded locked base and empty editable layer, sample a colour, trace, hide base to inspect, add layers for separate features, lock completed work and export.

## 4. Drawing engine and pixel integrity

The document is a raster grid, not a collection of vector strokes. Pencil size is specified in document pixels, independent of screen density and zoom. Use a hard binary brush footprint (round by default, exact 1-pixel pencil at size 1). Interpolate between input samples to avoid holes in fast strokes, but do not curve-smooth or antialias the result. Draw only into the active editable layer.

- Normal layer alpha compositing; display opacity must not modify layer source pixels.
- Nearest-neighbour viewport rendering, including high zoom. Fractional zoom and arbitrary rotation can produce display aliasing, but never change stored pixels.
- Pan, zoom and viewport rotation are non-destructive view transformations.
- Layer movement and resizing are separate editing operations. Preview transforms from the original layer, resample only on explicit commit, nearest-neighbour by default. Avoid cumulative degradation during previews.
- Canvas cropping must not resample pixels. Canvas extent changes should be explicit and undoable; define handling of clipped content before implementation. Prefer non-destructive clipping with recoverable out-of-canvas content (proposal).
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
- Two-finger tap undo and three-finger tap redo are optional proposed shortcuts; retain visible undo/redo controls.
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

Interaction options under discussion (do not assume all are required):

- Direct mode: existing touch-to-draw behaviour remains available.
- Preview mode: touch reveals the footprint without changing pixels; begin the stroke after a small drag threshold. Determine intentional single-dot placement and cancellation behaviour explicitly.
- Precision mode: move the cursor without marking; a separate pencil-down action (e.g. floating control operated by the other thumb) engages drawing, release lifts the pencil. This must not conflict with two-finger navigation.
- Phone movement was raised as an idea, not an agreed feature; favour predictable touch controls and avoid sensor-driven jitter.

Choose the final gesture based on real-device ergonomics. Preview alone must not create pixels or undo entries. Pencil and eraser should behave consistently.

### M1 hands-on feedback: live eyedropper loupe

Requested: while touching/dragging with the picker, show a live, enlarged pixel-sharp view of the sampled location, following the cursor without being obscured by the finger. Highlight the actual selected pixel or sampling footprint and display the live colour swatch. Honour the same effective cursor/offset mapping as drawing and show the real source pixels, not a washed-out opacity preview. Confirm selection on release is a proposed interaction.

Proposed sampling choices: exact 1 × 1 pixel (retain this as an essential option), 3 × 3 or 5 × 5 area average for noisy photo colours. Define edge and alpha handling if averages are implemented. Optional automatic return to pencil after picking is still a proposal. A loupe must not change document pixels.

### M1 hands-on feedback: crop and transform

Requested: prepare the base photograph entirely in TRACERR, using ordinary unlocked layer transformations rather than special photo-editing functionality.

Keep these operations distinct:
- Viewport pan/zoom/rotation: changes view only.
- Layer transform: move, resize and rotate the selected unlocked layer independently of the viewport; explicit confirm/cancel, and undo on commit.
- Canvas crop: changes document bounds and export dimensions without resampling pixels; rectangular crop handles with dimmed excluded area are a proposed UI.

Proposed refinements: proportional resizing with optional aspect-ratio unlock, angle snaps, horizontal/vertical flip, reset to original transform, precise pixel canvas dimensions and conventional crop aspect ratios. Preserve source photo data and avoid repeated resampling degradation. Non-destructive crop/transform and transforming all layers together (to preserve alignment after tracing starts) are desirable ideas, not yet confirmed next-pass scope. A locked layer must not accidentally move during a transform.

## 6. Minimal GUI

Maximise canvas space. Avoid permanent sidebars, especially on a phone. Proposed layout:

- Top bar: back/project, undo, redo, overflow menu.
- Small zoom and rotation indicators accessible while drawing.
- Bottom toolbar: pencil, eraser, eyedropper, move/transform, crop, layers.
- Current colour swatch and pencil diameter control, labelled in pixels.
- Collapsible layer drawer: thumbnail, name, selection, visibility, opacity, lock/unlock, reorder and add/delete.
- Background checkerboard for transparency; optional white preview.
- Landscape-friendly layout and reachable touch targets.

These are layout suggestions rather than fixed requirements. Prioritise actual use on a phone over a polished but cumbersome UI.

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

JSON should include a schema version, document dimensions, layer IDs/names, ordering, opacity, visibility, offsets/transforms, lock state and any independent export inclusion metadata if adopted. Do not require a special reference-layer role in the M2 model. Save source assets and raster layers losslessly where applicable. Internal autosave may use a working directory instead of rewriting the whole ZIP every stroke. Use atomic saves, recovery from interruptions and Android's system document picker for import/export.

Export options:
1. Transparent PNG, tracing layers composited without the base photo by default (M1 behaviour; resolve independent layer inclusion policy for M2 as described in section 3).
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

### M2 — layers and canvas editing

Confirmed direction: unified ordinary raster layers with individual locking, configurable base photo import defaults, multiple layers, visibility, opacity, names, selection, add/delete/clear and ordering; layer move/resize/rotation and canvas crop; pre-commit offset footprint preview and live eyedropper loupe. Keep normal compositing only. See sections 3 and 5 for agreed requirements versus open UX proposals. The owner will explicitly authorize the next implementation pass and its scope; do not implement every proposed refinement automatically.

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

## 9a. M2 brainstorming backlog after M1 hands-on use

| IDs | Item | Status |
| --- | --- | --- |
| B01–B02 | Live offset pencil/eraser footprint; position before committing a mark | Requested; activation gesture open |
| B03 | Live pixel-sharp eyedropper loupe | Requested |
| B04–B05 | Area-average sampling; automatic return to pencil | Proposed |
| B06–B07 | Canvas crop; base photo move/resize/rotation | Requested |
| B08–B10 | Non-destructive transforms/crop; exact dimensions/aspect ratios; transform all layers together | Proposed |
| B11–B16 | Multiple drawing layers; visibility; opacity; ordering; selection; add/delete/clear | Confirmed layer-system priority |
| B17–B19 | Unified ordinary layer model; lock/unlock; configurable photo import defaults | Agreed, supersedes special reference layer |
| B20 | Additional images imported as layers | Proposed |
| B21 | Export inclusion independent of lock | Agreed principle; exact export UI/policy open |

When M2 is authorized, regression-test M1 pixel integrity and gestures. Verify that preview-only actions create no marks, the picker loupe and actual sample agree at different zoom/rotation/offset settings, lock prevents all destructive layer edits but permits sampling and opacity/visibility/reordering, layer stacking and alpha compositing work, crop/export dimensions match, and transforms/crop are undoable. Verify import defaults and the agreed photo-exclusion workflow. Report physical-device checks separately from emulator tests.

## 10. CLI handoff

Read this file, AGENTS.md and development.md before planning implementation. M1 is the working baseline; do not restart it. Inspect existing repository files and local Android toolchain first. Keep the prototype small and buildable; do not implement all milestones in a single pass. Treat explicit product requirements as constraints, technical choices and optional gestures as proposals.

Maintain a short development/status log with decisions, test results, known issues and next steps. Prefer small testable commits. Document APK build/install instructions. Distinguish automated checks from real-device manual testing. Do not silently expand scope or introduce smoothing, network services or generic painting features.

The owner and chat will handle product/design brainstorming; CLI should focus on implementation, testing and practical technical feedback. Raise substantive UX/architecture tradeoffs, but resolve routine engineering details independently.

**Success means a pleasant, precise digital tracing-paper experience — not a feature checklist.**
