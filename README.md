# TRACERR M1

TRACERR is an offline Android prototype for manually tracing a photo on a
single transparent raster layer.

M1 passed the debug build, lint, and four instrumentation tests on the API 35
emulator. Emulator smoke tests also covered PNG export from the supplied
PSD reference and a 12 MP EXIF-rotated JPEG. Physical-phone validation is
pending before M2. See the [development log](development.md) for results and
the tested APK checksum.

## Build and install

Use JDK 17 or 21, Android SDK Platform 36, SDK Build Tools 36.0.0, and
platform-tools. Set `ANDROID_HOME` to the SDK directory.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK supports Android 9 (API 28) and newer. Copy the APK onto the phone
to install it without ADB. With a device or emulator connected, run the same
build, lint, and instrumentation checks used for the M1 handoff.

```sh
./gradlew :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest
```

## Use the prototype

1. Tap **Open** and choose a photo through Android's file picker. TRACERR keeps
   the photo's native dimensions after applying its orientation metadata.
   Imports that exceed the device's memory budget are declined.
2. Tap **Pick**, then touch the reference to sample its source colour. Set
   pencil or eraser diameter in document pixels using **px**. Toggle the
   reference with **Photo** or adjust its opacity in **Settings**.
3. Pan, pinch, and rotate with two fingers. Adding a second finger cancels the
   in-progress stroke. Tap the angle to reset it to zero, hold for 90° snap
   choices, or tap **Fit** to fit and reset. **Settings** contains rotation lock
   and finger offset (distance and direction). A stylus uses direct positioning.
4. Tap **PNG** to export the drawing at the original canvas size and orientation.
   The export preserves transparent pixels and excludes the reference.
   Export before quitting. M1 keeps the drawing in memory.

The PSD and PNG examples in [assets](assets/) are development fixtures. To try
the original photo in M1, export the PSD's `Layer 1` or `Layer 1 copy` as a PNG
in a PSD editor and open the PNG in TRACERR.

## Real-device acceptance

- Draw slowly and rapidly with the 1 px pencil, then erase, undo, and redo.
  Inspect the exported PNG at pixel zoom.
- Sample the same reference pixel at 30% and 100% displayed opacity.
- Compare the cursor and mark at 0°, 90°, and an arbitrary angle, with several
  zoom levels and offset directions. Check both finger and stylus if available.
- Switch between one and two fingers, lift one finger first, and check for
  stray marks. Try rotation lock, reset, Fit, and landscape.
- Import a multi-megapixel photo. Record the phone model, orientation, image
  dimensions, perceived stroke latency, and a memory reading such as
  `adb shell dumpsys meminfo io.github.hanenashi.tracerr`.
