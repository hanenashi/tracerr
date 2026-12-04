# TRACERR — brainstorm and development brief

Date: 2026-12-04
Status: Initial product direction agreed in chat; implementation details below are proposals unless explicitly marked as requirements.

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
- Import a photograph as a reference layer.
- Transparent raster drawing layers with normal alpha compositing only.
- Hard, pixel-sharp pencil and eraser, with diameter in actual document pixels. Fully opaque pencil marks and fully transparent erased pixels; no antialiasing, pressure-dependent opacity, smoothing or intermediate brush colours.
- Exact colour eyedropper.
- Adjustable layer opacity, visibility, ordering (up/down), creation, deletion and selection.
- Canvas size settings and cropping; distinguish canvas resizing from image resampling.
- Move and resize individual layers.
- Free viewport rotation with explicit snapping/reset to the original orientation.
- Optional offset drawing cursor for finger drawing.
- Undo and redo.
- Lossless PNG export at native canvas resolution with transparency preserved.
- Offline operation, no accounts, no cloud dependency.

Non-goals: gradients, curves, blend modes other than Normal, brush engines, filters, masks, AI, shape correction, vector paths, text tools, elaborate palettes, automatic tracing, or other general-purpose painting features. No per-stroke opacity controls. Layer opacity is enough.

## 3. Reference workflow

A photograph has a special role, but should use the same underlying layer model where practical.

- Locked against accidental drawing by default.
- Adjustable opacity, one-tap visibility toggle, replaceable and transformable.
- Excluded from export by default; optionally include it explicitly.
- The eyedropper can sample the original source colour, ignoring reference layer opacity and overlays. This is important when tracing a faded photograph. Also allow sampling the visible drawing/composite; distinguish these modes clearly.
- Keep a small automatic history of recently used colours. No complicated palette management.
- Import at original resolution by default, with explicit choices if the user wants a smaller document. Respect image orientation metadata and document the coordinate convention.

Typical use: import photo, reduce reference opacity, create a transparent layer, sample a colour, trace, hide reference to inspect the result, add another layer for another feature, export.

## 4. Drawing engine and pixel integrity

The document is a raster grid, not a collection of vector strokes. Pencil size is specified in document pixels, independent of screen density and zoom. Use a hard binary brush footprint (round by default, exact 1-pixel pencil at size 1). Interpolate between input samples to avoid holes in fast strokes, but do not curve-smooth or antialias the result. Draw only into the active editable layer.

- Normal layer alpha compositing; display opacity must not modify layer source pixels.
- Nearest-neighbour viewport rendering, including high zoom. Fractional zoom and arbitrary rotation can produce display aliasing, but never change stored pixels.
- Pan, zoom and viewport rotation are non-destructive view transformations.
- Layer movement and resizing are separate editing operations. Preview transforms from the original layer, resample only on explicit commit, nearest-neighbour by default. Avoid cumulative degradation during previews.
- Canvas cropping must not resample pixels. Canvas extent changes should be explicit and undoable; define handling of clipped content before implementation.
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
- Adjustable distance and direction, including zero. Suggested prototype default: 40 dp above the finger; validate on real hardware.
- Pencil, eraser and eyedropper must use the same effective cursor position.
- Show an accurate crosshair/brush footprint, including at high zoom.
- Stylus can use zero offset by default; pressure sensitivity disabled by default.
- Convert the displaced screen point through the inverse viewport transform before mapping to the layer pixel.
- No accidental drawing while manipulating the viewport or settings.

## 6. Minimal GUI

Maximise canvas space. Avoid permanent sidebars, especially on a phone. Proposed layout:

- Top bar: back/project, undo, redo, overflow menu.
- Small zoom and rotation indicators accessible while drawing.
- Bottom toolbar: pencil, eraser, eyedropper, move/transform, crop, layers.
- Current colour swatch and pencil diameter control, labelled in pixels.
- Collapsible layer drawer: thumbnail, name, selection, visibility, opacity, reorder and add/delete.
- Background checkerboard for transparency; optional white preview.
- Landscape-friendly layout and reachable touch targets.

These are layout suggestions rather than fixed requirements. Prioritise actual use on a phone over a polished but cumbersome UI.

## 7. Project storage and export

Proposed portable project format: a .tracerr ZIP archive containing ordinary PNG layers plus JSON metadata.

    portrait.tracerr
      project.json
      reference.jpg (or original supported image format)
      layers/
        001.png
        002.png
        003.png
      preview.png (optional)

JSON should include a schema version, document dimensions, layer IDs/names, ordering, opacity, visibility, offsets/transforms and reference role. Save source assets and raster layers losslessly where applicable. Internal autosave may use a working directory instead of rewriting the whole ZIP every stroke. Use atomic saves, recovery from interruptions and Android's system document picker for import/export.

Export options:
1. Transparent PNG, visible drawing layers composited (default).
2. White background PNG.
3. ZIP of individual transparent PNG layers for Photoshop or other editors, preferably aligned to document coordinates or accompanied by offset metadata.

No forced background or reference inclusion. Preserve source document resolution. Editable layer pixels are separate from flattened export; export does not modify the project.

## 8. Suggested technical direction (CLI may refine)

- Kotlin, native Android.
- Jetpack Compose for surrounding UI, with a custom Android drawing surface/Canvas and explicit raster operations. Choose the simplest reliable rendering/input integration.
- ARGB_8888 bitmaps for initial storage; ensure correct alpha handling, no filtering/antialiasing where prohibited.
- Changed-region or tile-delta undo instead of full-document snapshots for each stroke. One undo entry per completed stroke; layer operations also undoable.
- Avoid expensive full-layer or full-document allocations on every motion event. Invalidate only as necessary; keep input responsive.
- A 4000 x 3000 RGBA bitmap is about 46 MiB before overhead; multiple layers and history can quickly exhaust app memory. Start simple, use a bounded history, measure on device, add tiled storage if demonstrated necessary.
- Keep rendering, document state, input/gestures, persistence and UI separated enough to test independently, without premature framework or plugin abstractions.
- No Internet permission needed for the core app. No unnecessary runtime permissions.

## 9. Implementation milestones

### M1 — physical drawing prototype (do this first)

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

Multiple layers, reordering, opacity, visibility, names, selection, delete, layer move/resize, canvas dimensions and cropping. Keep normal compositing only.

### M3 — persistence and workflow polish

Portable project format, reliable autosave/reopen, crash recovery, additional export options, recent colours and UI refinements. Move basic persistence earlier if needed to avoid losing substantial test drawings.

### Acceptance checks for M1

- A 1-pixel diagonal stroke contains only the exact selected colour and transparent background, without gaps or antialiased edges.
- Eraser clears pixels rather than painting white.
- Sampling a reference pixel at 30% displayed opacity returns the same source colour as at 100%.
- Pencil diameter in document pixels remains unchanged at different zoom levels.
- Cursor and actual mark coincide at 0, 90 and arbitrary angles (e.g. 37 degrees), at multiple zooms and with offset enabled/disabled.
- Rotation and pinch gestures introduce no stray marks; navigation never consumes undo entries.
- After navigation alone, underlying raster data remains identical. PNG export has unchanged document dimensions and orientation and excludes the reference by default.
- Undo/redo restores pixel contents exactly.
- Real-phone tests include rapid strokes, multitouch transitions, landscape and a multi-megapixel photo. Measure responsiveness and memory; do not invent results.

## 10. CLI handoff

Read this file before planning implementation. Inspect existing repository files and local Android toolchain first. Keep the prototype small and buildable; do not implement all milestones in a single pass. Treat explicit product requirements as constraints, technical choices and optional gestures as proposals.

Maintain a short development/status log with decisions, test results, known issues and next steps. Prefer small testable commits. Document APK build/install instructions. Distinguish automated checks from real-device manual testing. Do not silently expand scope or introduce smoothing, network services or generic painting features.

The owner and chat will handle product/design brainstorming; CLI should focus on implementation, testing and practical technical feedback. Raise substantive UX/architecture tradeoffs, but resolve routine engineering details independently.

**Success means a pleasant, precise digital tracing-paper experience — not a feature checklist.**
