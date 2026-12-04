# TRACERR

TRACERR is an offline Android app for manually tracing photos with hard,
pixel-sharp raster tools. The current prerelease covers M2 layers, canvas
editing, offset brush preview, and the eyedropper loupe. See
[Releases](https://github.com/hanenashi/tracerr/releases) for the APK and
[development.md](development.md) for validation results.

## Build and install

Use JDK 17 or 21, Android SDK Platform 36, SDK Build Tools 36.0.0, and
platform-tools. Set `ANDROID_HOME` to the SDK directory.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK supports Android 9 (API 28) and newer. You can also open the APK on the
phone to start Android's installer. Export unfinished drawings before updating
or quitting. M2 keeps documents and undo history in memory.

Run build, lint, and instrumentation checks against an Android emulator or
an explicitly selected test device.

```sh
./gradlew :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest
```

## Trace and edit

1. Tap **Open** and choose a photo. Import applies the photo’s orientation
   metadata and keeps the decoded dimensions within a device memory limit.
   **Settings** controls the lock, visibility, opacity, and whether a drawing
   layer is added above future imports.
2. Tap **Layers** to select a layer. The drawer has a thumbnail, visibility
   and lock controls, plus actions for names, opacity, ordering, clearing and
   deleting. Unlock a layer before drawing, erasing, clearing, transforming,
   or deleting it. **Photo** toggles the original photo’s visibility.
3. Pan, pinch, and rotate with two fingers. Tap the angle to reset it to zero,
   hold it to snap to a right angle, or tap **Fit** to fit and reset the
   viewport. **Settings** has rotation lock and finger offset.
4. Set the pencil or eraser diameter with **px**. With offset preview enabled
   and a nonzero finger offset, touch to see the footprint. Tap and lift
   quickly for a dot, or drag past the touch threshold to start a stroke from
   the displayed footprint. Hold still and lift to preview without marking.
   Turn off **Preview offset strokes** for immediate drawing with an offset.
5. Tap **Pick** and drag to inspect a magnified pixel grid and swatch. Release
   to pick the highlighted pixel and return to Pencil. Hold **Pick** to select
   the original photo, the selected layer, or the visible composite. Single
   layers are sampled independently of their opacity, visibility and lock.
6. In **Layers**, choose **Transform selected layer** on an unlocked layer.
   Drag it to move it, or use **Scale** and **Angle**. **Crop canvas** lets you
   drag a rectangle or enter **Bounds** in pixels. Tap **Apply** or **Cancel**.
   Undo restores the preceding placement or canvas bounds. A crop retains
   off-canvas pixels, so expanding the bounds can reveal them again.
7. Tap **PNG** to export visible layers marked **Include in PNG**. The photo
   starts excluded. A visible, locked drawing layer still exports when
   included. PNG uses the current canvas dimensions, transparent background,
   and document orientation.

**Cancel a stroke:** While your drawing finger is still down, briefly touch
the canvas with a second finger. This rolls back the entire unfinished pencil
or eraser stroke without using an undo step. You can keep both fingers down
to pan, zoom, or rotate. Lift both before starting the next stroke.

The supplied [assets](assets/) are development fixtures. To try the original
photo, export `Layer 1` or `Layer 1 copy` from the PSD as a PNG and open it in
TRACERR.

## Real-device acceptance

- Try rapid strokes, single dots, erasing, and a hold-and-release preview.
  Add a second finger mid-stroke and confirm that the entire unfinished
  stroke rolls back, lifting one finger leaves no stray mark, and Undo still
  targets the last completed edit. Compare the footprint to the result at
  several zooms, angles and offset directions.
- Pick the same source pixel with the photo dimmed, hidden, and locked.
  Compare the loupe’s highlighted pixel and swatch to the picked colour.
- Create, rename, reorder and lock layers. Check that Undo crosses layers
  in edit order. Export with a locked drawing and the default photo exclusion.
- On a large photo, try moving, scaling, rotating, cropping, undoing, and
  drawing across the transformed layer boundary. Check viewport behaviour
  in landscape. Record responsiveness and memory separately from emulator
  results, for example with `adb shell dumpsys meminfo io.github.hanenashi.tracerr`.
