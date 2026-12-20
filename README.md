# TRACERR

TRACERR is an offline Android app for manually tracing photos with hard,
pixel-sharp raster tools. [Releases](https://github.com/hanenashi/tracerr/releases)
has the latest prerelease APK and checksum.
[Český návod a stažení](https://hanenashi.github.io/tracerr/) provides a short
Czech introduction, download link, screenshots and user help.
[development.md](development.md) records design decisions and validation.

## Build and install

Use JDK 17 or 21, Android SDK Platform 36, SDK Build Tools 36.0.0, and
platform-tools. Set `ANDROID_HOME` to the SDK directory.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK supports Android 9 (API 28) and newer. You can also open it on the
phone to start Android's installer. Save unfinished drawings as editable projects before updating or quitting.
Undo history stays in memory for the current editing session.

With only your intended test handset or emulator available to ADB, run:

```sh
./gradlew :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest
```

## Trace

- Tap anywhere on the empty canvas or use the folder icon to open a photo or
  editable project. Import applies EXIF orientation and
  keeps the decoded resolution within memory limits. Settings controls
  lock, visibility, opacity, and drawing-layer defaults for future imports.
- Tap the **px** number for an exact diameter or drag it horizontally to
  adjust it while looking at the canvas (1–200 px). Pencil and eraser remember separate
  sizes. The live preview uses the current zoom and angle, with the selected
  pencil colour or a cyan eraser mask. It appears at the last valid cursor
  position, or at the canvas centre when there is no recent cursor.
- With a nonzero finger offset (up to 200 dp) and offset preview enabled, touch to reveal
  the footprint. Tap quickly to place a dot, drag past touch slop to draw
  or erase, or hold still and lift after the long-press interval to leave
  the canvas as it was. The **Preview offset strokes** switch controls
  that behaviour.
- Choose the eyedropper to magnify and sample. Its source control selects the
  original photo, the active layer, or the visible composite. Release to
  confirm the highlighted pixel or 3 × 3 / 5 × 5 area average and return to
  Pencil. Sampling one layer ignores its lock, visibility, and display opacity.
  Set the picker’s own offset distance and direction in Settings; these and
  the pencil/eraser offset are remembered independently. Area samples
  average in-bounds, nontransparent pixels weighted by alpha.
- Tap the pencil colour swatch for presets, hue/saturation/value controls, and
  exact RGB hex input. The photo palette suggests black, white and up to
  eight actual source colours; regenerate it after cropping or moving the
  base photo. Personal presets stay separate. Tap **Custom colour…**, set
  HSV or hex, then Apply colour, Cancel, or return to Presets to hold a
  personal slot and save the preview for future projects. Recent colours remember
  the eight most recently applied distinct colours across projects. Hold the
  toolbar colour swatch to switch to the previous colour.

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
  Settings. Enable **Pixel grid** under Gestures to see document-pixel edges
  when one pixel spans at least 24 screen pixels. The grid defaults to off
  and is temporarily hidden while navigating with multiple fingers.
- Enter Immersive mode with the toolbar's corner icon or a four-finger tap.
  Use **Restore controls**, a four-finger tap, or Android Back to return.
  Toolbars and panels overlay the canvas and preserve its viewport. Android
  Back dismisses panels, cancels an edit preview, or warns before leaving an
  editor with edits.

## Layers, crop, and resize

- Open **Layers** to select, rename, add, clear, delete, reorder, show, lock,
  and set opacity for layers. Individual pixel edits require an unlocked
  layer. Tap the photo shortcut to toggle visibility, or hold to compare the
  original photo at full opacity. Release restores the tracing display.
- Hold a layer eye in Layers to inspect only that layer; hold again, use
  Exit solo, or close the panel to restore the display. Choose **Duplicate
  layer** from the layer's More actions to create an independent copy above
  it, including its lock, visibility, opacity and PNG inclusion.
- **Merge down** combines a selected layer with the one below it using Normal
  compositing. Both must be visible and unlocked, with the same **Include
  in PNG** setting. The result uses 100% layer opacity, with both original
  opacities baked into its pixels. Undo restores both layers.
- **Transform selected layer** previews movement, uniform scaling, and
  rotation. Drag to move or choose **Scale** or **Angle**, then apply or cancel.
- From the upper Canvas tools icon, choose **Crop canvas** for eight handles for corners and edges. Drag inside to
  reposition the crop or outside to pan. **Bounds** accepts exact coordinates
  and dimensions. Crop clips without resampling. Expand the bounds to reveal
  retained pixels in the current session. **Canvas bounds** opens exact entry
  directly.
- **Resize image** changes actual document resolution. Enter both dimensions
  or let width or height drive the other from the current canvas proportions.
  The panel shows the resulting pixel dimensions before applying. Resize
  uses nearest-neighbour resampling across all layers, including locked
  layers and retained off-canvas content, and can be undone.
- **Bucket fill** in the lower tool bar fills a connected exact-colour region
  on the selected visible, unlocked layer when you release the finger. Hold
  or drag to see the exact region preview first. A second finger cancels
  the preview. If calculation is still pending at release, the fill finishes
  in the background. Tap
  **Gap** or hold the bucket icon for settings, or drag the Gap readout
  horizontally to adjust the gap directly. Choose Selected layer for
  ordinary fill or Visible drawing layers for boundaries on other visible
  layers, excluding the base photo. Set gap closure from 0–20 document px
  to bridge breaks temporarily; large settings may close narrow passages.
  Filling can be cancelled while processing, and Undo restores the previous
  layer in one step.
- **Fill layer** (bucket icon in Layers) fills an empty unlocked selected layer with the
  current opaque colour across the current canvas. Move it below your drawing
  and include it in PNG for a solid background. Undo restores the empty layer.
- Export PNG from the folder menu. The output contains visible layers marked
  **Include in PNG**, at the current canvas dimensions and document
  orientation. The photo starts excluded. Locking an included layer leaves
  its export eligibility intact.

The supplied [assets](assets/) are development fixtures. To try the original
photo, export `Layer 1` or `Layer 1 copy` from the PSD as a PNG and open it in
TRACERR.

## Editable projects

The folder menu offers **Open photo or project**, **Save project**, **Save
project as…**, and **Export PNG**. First Save opens Android’s
document picker. Further Save actions overwrite the associated file; Save As
chooses a new destination. Before leaving or replacing a changed document,
choose Save, Don't save, or Cancel.

A .tracerr file contains versioned JSON and independent PNG layer rasters
clipped to the current canvas, including hidden and PNG-excluded layers.
Reopen restores layer order, names, flags, selected layer, photo identity,
current colour/tool and viewport. Transformed layers are sampled onto the
document grid. Undo history and pixels outside the saved canvas are absent
from reopened projects; the live session retains them. PNG export remains
independent. Saving prepares a complete archive before writing through the
Android document provider. Provider-dependent overwrite failures are reported.

## Real-device acceptance

The owner tested M3 on Teneichan (Pixel 10a, Android 17). The owner confirmed B47 gap adjustment works. The B48–B52 release awaits
physical-device validation.

- Try the recent-colour shortcuts, hold-to-compare photo, solo and duplicate
  layers. Check live bucket preview latency with large photos and the pixel
  grid during high-zoom rotation. Selection (B53) is deferred.

- Save, reopen, overwrite, Save As, and export via the device document picker;
  test dirty-document prompts and cancelled operations.
- Verify the compact menus, layer actions, settings tabs and keyboard insets,
  fixed eyedropper indicator, photo-derived palette and custom colour panel
  at handset size. Try a white-filled layer beneath the tracing and PNG export.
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
