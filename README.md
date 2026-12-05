# TRACERR

TRACERR is an offline Android app for manually tracing photos with hard,
pixel-sharp raster tools. [Releases](https://github.com/hanenashi/tracerr/releases)
has the latest M2 prerelease APK and checksum.
[development.md](development.md) records design decisions and validation.

## Build and install

Use JDK 17 or 21, Android SDK Platform 36, SDK Build Tools 36.0.0, and
platform-tools. Set `ANDROID_HOME` to the SDK directory.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK supports Android 9 (API 28) and newer. You can also open it on the
phone to start Android's installer. Export unfinished drawings before updating
or quitting. Documents and undo history live in memory.

With only your intended test handset or emulator available to ADB, run:

```sh
./gradlew :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest
```

## Trace

- Open a photo with the folder icon. Import applies EXIF orientation and
  keeps the decoded resolution within memory limits. Settings controls
  lock, visibility, opacity, and drawing-layer defaults for future imports.
- Tap the **px** number for an exact diameter or drag it horizontally to
  adjust it while looking at the canvas. Pencil and eraser remember separate
  sizes. The live preview uses the current zoom and angle, with the selected
  pencil colour or a cyan eraser mask. It appears at the last valid cursor
  position, or at the canvas centre when there is no recent cursor.
- With a nonzero finger offset and offset preview enabled, touch to reveal
  the footprint. Tap quickly to place a dot, drag past touch slop to draw
  or erase, or hold still and lift after the long-press interval to leave
  the canvas as it was. The **Preview offset strokes** switch controls
  that behaviour.
- Choose the eyedropper to magnify and sample. Its source control selects the
  original photo, the active layer, or the visible composite. Release to
  confirm the highlighted pixel and return to Pencil. Sampling one layer
  ignores its lock, visibility, and display opacity.

## Gestures and controls

- Use two fingers to pan, pinch, and rotate. Tap the angle to reset to zero
  or hold for right-angle snaps. The Fit icon fits the canvas and resets the
  viewport. Rotation lock is in Settings.
- **Cancel a stroke** by touching the canvas with a second finger while the
  drawing finger is still down. The entire unfinished pencil or eraser stroke
  rolls back without using an undo step. Keep both fingers down for navigation
  or lift both before drawing again.
- A quick **two-finger tap** undoes a completed edit, **three** redoes, and
  **four** toggles the interface. These shortcuts fire on the last release.
  An unfinished stroke takes precedence over the tap shortcuts. Undo and
  Redo are also available from the toolbar. Tap shortcuts can be disabled in
  Settings.
- Enter Immersive mode with the toolbar's corner icon or a four-finger tap.
  Use **Restore controls**, a four-finger tap, or Android Back to return.
  Toolbars and panels overlay the canvas and preserve its viewport. Android
  Back dismisses panels, cancels an edit preview, or warns before leaving an
  editor with edits.

## Layers, crop, and resize

- Open **Layers** to select, rename, add, clear, delete, reorder, show, lock,
  and set opacity for layers. Individual pixel edits require an unlocked
  layer. The photo shortcut toggles the original photo's visibility.
- **Merge down** combines a selected layer with the one below it using Normal
  compositing. Both must be visible and unlocked, with the same **Include
  in PNG** setting. The result uses 100% layer opacity, with both original
  opacities baked into its pixels. Undo restores both layers.
- **Transform selected layer** previews movement, uniform scaling, and
  rotation. Drag to move or choose **Scale** or **Angle**, then apply or cancel.
- **Crop canvas** has eight handles for corners and edges. Drag inside to
  reposition the crop or outside to pan. **Bounds** accepts exact coordinates
  and dimensions. Crop clips without resampling. Expand the bounds to reveal
  retained pixels.
- **Resize image** changes actual document resolution. Enter both dimensions
  or let width or height drive the other from the current canvas proportions.
  The panel shows the resulting pixel dimensions before applying. Resize
  uses nearest-neighbour resampling across all layers, including locked
  layers and retained off-canvas content, and can be undone.
- Export PNG with the export icon. The output contains visible layers marked
  **Include in PNG**, at the current canvas dimensions and document
  orientation. The photo starts excluded. Locking an included layer leaves
  its export eligibility intact.

The supplied [assets](assets/) are development fixtures. To try the original
photo, export `Layer 1` or `Layer 1 copy` from the PSD as a PNG and open it in
TRACERR.

## Real-device acceptance

`v0.2.0-rc.2` is installed and checksum-verified on Teneichan (Pixel 10a,
Android 17). The checks below are still pending on that handset.

- Try tap timing, slower finger arrivals during drawing, and pinch/rotate at
  different zooms. Confirm that aborting a stroke leaves Undo aimed at the
  last completed edit.
- Try Normal and Immersive in portrait and landscape, including restoring
  toolbars and dismissing overlays with Android Back. Check target sizes and
  that the artwork stays at the same screen point when only the UI changes.
- Compare odd/even pencil and eraser footprints at several angles and zooms.
  Try exact entry, direct drag, cancelled adjustment, and dot placement.
- Drag all crop handles, pan outside the crop, and expand cropped bounds to
  recover pixels. Check exact free and proportional resize exports and undo.
- Merge two partially opaque, transformed layers, then undo and redo. Check
  exports with excluded and locked layers and a memory reading on a large
  multi-layer photo, for example with
  `adb shell dumpsys meminfo io.github.hanenashi.tracerr`.
