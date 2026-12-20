# TRACERR development log

## 2026-12-04 — Codex setup

- Read `brainstorm.md`. M1 is the physical drawing prototype. Application
  implementation awaits the owner's instruction.
- The primary, explorer, worker, and reviewer use GPT-5.6 Luna at low
  reasoning. The installed catalog offers low, medium, high, xhigh, and max
  for Luna. GPT-6.2 Astra also offers ultra. Use Astra at high for complex
  engineering in a solo session using the command in [AGENTS.md](AGENTS.md).
- Codex CLI 0.174.0 selects V1 for GPT-5.6 Luna and V2 for the GPT-6 models
  inspected. The model catalog can select V2 even with the feature flag
  off. V1 enforces the configured two-open-subagent cap and one level of
  delegation. Keep the configured model for sessions that delegate.
  [CLI 0.174.0 schema](https://github.com/openai/codex/blob/rust-v0.174.0/codex-rs/core/config.schema.json)
- Validation used a temporary trusted Codex home and a loopback mock API.
  Strict config loading passed, and the CLI discovered and started all three
  roles at their configured model and effort. It rejected a third open
  subagent and a nested spawn with a free slot. The solo Astra override
  used high reasoning with delegation disabled. Live model execution was
  outside this check.
- Launch Codex from the TRACERR root or use `codex -C /path/to/tracerr`.
  The workspace must be trusted for project settings and roles to load.
  The cap applies per session. Roles inherit sandbox permissions and service
  tier from their parent. Explorer and reviewer read-only behavior is
  specified by instructions. Revalidate the cap and depth after catalog,
  CLI, or model changes.
- Once M1 is authorized, inspect the PSD and both PNG fixtures, check the
  Android build and device tooling, and record the findings before coding.

## M1 — reference and toolchain preflight

- The PSD is 1000 × 1343, 8-bit RGB, with five normal pixel layers and no
  masks. The white Background, bounded drawing Layer 2, and bounded drawing
  Layer 3 are visible at 100%. Hidden Layer 1 is a full-canvas reference at
  20% and hidden Layer 1 copy is at 100%. The reference shows a bearded man
  in a striped blue jacket and pink scarf. Extracted the reference to a
  temporary PNG for validation, preserving the supplied PSD.
- A.png and B.png are both 1000 × 1343 RGB with no transparency. A contains
  exactly three colours (white, dark brown, black). B contains nine,
  adding flat clothing and scarf colours. Visual inspection shows hard,
  irregular hair and beard lines and flat colour boundaries. Use those as
  targets and verify transparency independently on exported pixels.
- Beechan has JDK 21 (also 17), Android SDK platform 36 and build tools
  36.0.0, Gradle 9.4.1, AGP 9.2.1, ADB, and a KVM-capable API 35 emulator.
  No physical device was connected to ADB at preflight.

## M1 — prototype and verification

- The M1 implementation and test suite are in commit `78920d7`. The README
  lists the commands for reproducing the emulator checks and the checks still
  required on a physical phone.
- Built a native Kotlin app with a custom Android View, one reference photo
  and one transparent drawing layer. Android's document picker handles
  import and PNG export. Import applies EXIF orientation and decodes to
  sRGB at native dimensions within a device memory limit. The reference
  uses a white preview while visible and a checkerboard when hidden, with
  source-colour sampling independent of the preview. Finger offset defaults
  to off, with adjustable distance and direction in Settings.
- The cursor and pencil share the same binary brush geometry. Two fingers
  cancel the current stroke and suppress drawing until all pointers lift.
  Undo uses exact 32 × 32 tile snapshots, with up to 32 strokes and a 12 MiB
  history budget. At least one undo is retained for an oversized stroke.
  Documents remain in memory until the app exits or the photo is replaced.
- **Delegated** one bounded raster-layer implementation to `tracerr_worker`
  using the project-local GPT-5.6 Luna/low preset. An ephemeral V1 launch
  could not fork its full transcript, so the same assignment ran with a
  narrow handoff. The relay reported 38,149 tokens. The coordinator corrected
  tile replay and redo preservation, then shared brush geometry with the
  cursor and verified the integrated code. Future ephemeral delegations can
  start with the narrow handoff to avoid the failed launch and context copy.
- **Direct** work covered asset inspection, build setup, document I/O,
  viewport and touch handling, controls, integration, tests, and APK signing
  verification. Shell and Android tooling handled discovery and checks
  without an explorer or duplicate reviewer pass. No Astra session was
  needed. Real-phone findings will determine whether any remaining gesture
  or performance issue warrants a focused Astra handoff.
- **Automated** API 35 emulator checks passed all four instrumentation tests
  for the binary raster, transparent erase, exact undo/redo, source sampling
  at different opacities, offset placement across rotations and zooms,
  multitouch transitions, and unchanged pixels during navigation. The debug
  build and lint passed. Lint reports prototype localization, icon, backup
  configuration, and toolchain update warnings.
- **Emulator UI** smoke-tested the PSD-derived photo through Android's
  picker. The 1000 × 1343 export contained 111 opaque sampled-colour pixels
  and otherwise transparent pixels. Also imported a 12 MP EXIF-rotated JPEG,
  drew in portrait, rotated to landscape, used Fit and the 90° snap, and
  verified that the exported PNG kept the 3000 × 4000 oriented dimensions.
  One emulator PSS sample with the large photo was 90,484 KiB.
- **M1 hardware**. The owner confirmed successful testing on the Pixel before
  authorizing M2. The tested M1 debug APK had SHA-256
  `2e1058aa2a0104570430c49c2f382fb1d8c5faf52458e0d3a5d85b8a02f60e8a`.

## 2026-12-05 — M2 prerelease

- Pulled the owner’s updated brief at `9662d6b`. Implemented ordinary layers
  and configurable import defaults first (`bf2ee54`), then staged
  transform/crop (`31cd5f8`), offset preview (`a08beba`), and the loupe.
  The existing Bresenham strokes, binary brush geometry and tile deltas
  remain the drawing engine.
- Export uses normal alpha compositing of visible layers marked **Include in
  PNG**. The imported photo starts excluded. Locks are editing permissions
  only. New-photo defaults are stored for future imports. Undo and redo are
  document-wide and include layer changes, strokes, placement and bounds.
- Layer movement, uniform scale, and free-angle rotation are stored as
  placement metadata and previewed from source pixels. A subsequent stroke
  on a transformed layer prepares an editable document-grid raster with
  nearest-neighbour sampling, on the same undo step as the stroke. That
  operation can resample the layer. Crop retains off-canvas data and can be
  expanded through **Bounds**. Documents, retained pixels, and history are
  in-memory and subject to allocation limits.
- Nonzero finger offset defaults to a pre-mark preview. A quick tap places
  a dot, a drag beyond touch slop starts at the shown footprint, and a
  stationary hold past the Android long-press interval releases without
  painting. The settings switch preserves M1 direct offset drawing. The
  loupe previews one exact pixel from the photo or selected layer, or from
  the visible composite. It confirms on release and returns to Pencil.
- One GPT-5.6 Luna/low `tracerr_reviewer` pass checked edit history,
  locking, crop clipping and export eligibility. It found no actionable
  issues. The relay reported 13,076 tokens. Implementation, tests,
  integration, packaging and release work were performed directly. Astra
  and additional discovery or worker agents were unnecessary.
- Physical-device questions include the tap-versus-hold timing, where the
  loupe is easiest to see, discovery of its source menu, crop precision,
  and transform slider ergonomics on a narrow or rotated screen. Check
  latency and memory on large layered photos. M2 has no persisted projects
  or autosave.
- Validation passed at each stage on an isolated API 35 emulator (six tests
  after layers, seven after transforms/crop, eight after brush preview, nine
  with the loupe). The final APK passed the debug build, lint, all nine
  instrumentation tests, and APK Signature Scheme v2 verification. An
  emulator UI smoke test imported the PSD-derived photo, moved it, cropped
  the canvas, traced, and produced a 500 × 614 RGBA PNG containing only the
  opaque stroke and transparency. See Pixel feedback below for handset status.
- Prerelease APK `TRACERR-0.2.0-rc.1-debug.apk` targets API 36 and supports
  API 28 and later. SHA-256
  `fa9d13677a09f3766f35bdb39bf4f2a5dc895b89c3beff7bebb2f5d9fd2cea05`.

### Pixel feedback

- The owner singled out two-finger stroke cancellation as especially useful
  on Teneichan with `0.2.0-rc.1`. Preserve the gesture in future preview
  refinements. A second touch while the drawing finger is still down rolls
  back the unfinished stroke without adding an undo entry. The remaining
  M2 handset checks are pending.

### Launcher icon

- Wired the supplied `assets/tracerr-icon.png` into both launcher icon entries
  using density-specific PNG resources. Debug build and lint passed. APK
  inspection confirmed all five densities and transparent corners.

## 2026-12-05 — M2 refinement B22–B31

- Pulled the updated brief at `4ff90a6`. Kept the existing agent configuration
  and the owner’s launcher art from `assets/tracerr-icon.png`.
- Crop handles are hit-tested in screen space and dragged in document space.
  Inside drags move the rectangle, outside drags pan, and numeric Bounds
  still recovers clipped pixels. Live dimensions are integers. Cropping and
  undo leave the viewport at its current anchor. Image Resize is a separate
  operation with Free, width-driven, and height-driven modes. The cropped
  dimensions supply the ratio and the current top-left is the scaling anchor.
  Resize validates output and retained extents against a memory budget before
  committing all layer pixels and bounds as one edit. Nearest-neighbour
  resampling can discard source detail, especially on downsampling. Undo
  retains the previous source pixels and placement.
- Normal Merge Down bakes both opacities and transforms into a 100%-opacity
  layer at the lower layer’s stack position, retaining the union of raster
  extents where allocation permits. Locked, hidden, and incompatible export
  pairs are blocked. A merge involving the original photo carries its photo
  shortcut to the result. Undo restores both original layers and settings.
- Finger chords wait for final release, require arrivals within 130 ms and
  release within 300 ms, and use Android touch slop plus relative pointer
  movement to separate taps from navigation. Once a stroke starts, a second
  finger cancels it and suppresses shortcuts for that sequence. Direct finger
  mode reserves the potential tap before starting the first stroke, while
  stylus and direct mode with both shortcut switches off keep touch-down
  behaviour.
- Toolbars, layer/settings panels, and immersive restore are overlays on a
  fixed full-window canvas. Explicit Fit reserves stable space for controls
  and insets. Back dismisses the overlay or edit preview, restores immersive
  controls, or warns before leaving an edited document. The user can adjust
  brush sizes with a horizontal drag or exact input. Independent pencil and
  eraser sizes are stored as preferences. The live preview uses the same
  binary mask as the raster writer, with nearest-neighbour rendering.
- Delegated only the icon glyph implementation to the configured Luna/low
  worker. The first invocation could not select the local role and produced
  no changes. The V1 retry succeeded (relay reported 13,545 tokens).
  Compilation caught drawable type and alpha errors, which were corrected
  during integration. Geometry, raster edits, gesture arbitration, UI
  integration, tests and publishing were direct. Astra was unnecessary.
- B32 and M3 remain deferred. Phone checks are pending for tap timing,
  hit targets at far zoom, landscape overlays and system bars, brush drag
  comfort, and memory pressure during resize and merge of large documents.
- The isolated API 35 emulator passed 11 tests after crop/resize, 12 after
  Merge Down, 13 after shortcut arbitration, 14 after overlays, and 15 after
  the brush preview. The final build and lint passed. The brush test compares
  both the pencil preview and eraser mask against actual rendered pixels at
  1, 5, and 8 px, including 37° and 90° view rotation. A UI smoke check also
  imported the PSD-derived photo, dragged diameter from 1 to 11 px, restored
  immersive controls in both orientations, and closed Layers with Android
  Back. The Pixel was outside this validation.
- Signed debug APK `TRACERR-0.2.0-rc.2-debug.apk`, SHA-256
  `00c02756742b3717469e0fa84632832571a52b0ce68b898bd798ba57e253af2e`.

### Teneichan deployment

- Installed the published APK in place on the Pixel 10a running Android 17.
  Wireless ADB did not connect. The existing Shizuku shell installed the APK
  from a temporary on-device file after a streamed install failed. Both
  temporary copies were removed.
- Verified Android reports `versionName=0.2.0-rc.2` and `versionCode=3`.
  The installed APK's SHA-256 matches the published prerelease. Hands-on
  validation is still pending.

## 2026-12-20 — M3 manual projects and UI refinements B33–B42

- B33–B35: version 1 project archives contain JSON and bounded per-layer PNG
  snapshots at full source opacity, normalized to the current canvas.
  Hidden/excluded layers and photo identity survive. Reopen begins clean
  history. The live revision checkpoint follows undo/redo and distinguishes
  branches, so Save can suppress unnecessary dirty prompts. Workspace stores
  relative fit zoom, view angle, center, tool and colour. File actions use
  the platform picker with URI grants, and the empty canvas is a single Open
  target. Save stages a complete archive in cache before provider overwrite.
  A provider that fails during its final write may leave a partial destination;
  the in-memory document and dirty checkpoint survive. Files have dimension,
  layer-count, archive and memory limits. A transformed source is sampled
  onto the saved document grid, with normal bitmap premultiplication precision.
- B36–B39 and B41: closed solid amber versus open outline locks, cog glyph,
  edge-inset-aware card sizing with a fixed header and scrolling content,
  separate rounded capsule scroll containers, and an upper Canvas tools
  popup for Crop, Resize and Bounds. File actions group under the folder
  icon. Fit reserves the capsule margins; ordinary overlay and immersive
  changes leave the viewport alone. Layer-only transforms stay in Layers.
- B40: separate persistent eyedropper distance/direction and sample size.
  Composite samples use the document grid; individual layers use the inverse
  transformed source grid. Valid sample centers must be within the current
  canvas, transparent samples contribute no weight, and remaining RGB is
  alpha-weighted and rounded to nearest integer. The highlighted region
  matches the chosen source grid, including its transform. Release commits
  the opaque RGB and returns to Pencil. Drawing offset and history remain
  independent.
- B42: ten opaque presets. A tap applies a preset; HSV sliders or exact RGB
  hex entry update the preview, Apply commits it, and Close discards an
  unapplied colour. Holding a preset stores the preview into that slot in
  preferences. Overrides are shared by projects. Active colour is saved
  in the workspace. No colour selection creates a drawing-history edit.
- Tokebako workflow: direct shell inspection, implementation, regression
  checks and release work. One narrow Luna/low CLI relay attempted to hand
  ColourPanel.kt to the configured worker. The CLI reported the project
  configuration untrusted and the role unavailable (unknown agent_type),
  with no delegated changes. It reported 20,192 tokens. No retry or alternate
  agent was used; the colour panel was implemented directly. Configuration
  remained unchanged. No Astra escalation was necessary.
- API 35 isolated emulator: original 15 tests passed after persistence
  implementation, 16 with archive round-trip and revision coverage, 16 after
  GUI changes, 17 with alpha-weighted area sampling, and 18 with colour
  panel coverage. Final debug build and lint passed (warnings remain).
  Actual SAF smoke check opened the supplied A.png, created a project,
  reopened the project, drew a stroke, overwrote the same file without a
  picker, verified separate photo/ink PNGs inside the archive, and used
  Save As to create another file. Android may append a provider-specific
  suffix when using a duplicate filename. Settings header and scroll body
  were inspected on the 1080 × 2400 emulator in both orientations.
- Physical-device testing remains pending by owner request, including
  keyboard/insets across Android versions, lock/cog legibility, gesture
  ergonomics, palette overrides and large-document memory. No continuous
  autosave or off-canvas backup is included. Retain the previous Pixel
  installation until the next hands-on pass.
- Debug prerelease 0.3.0-rc.1, versionCode 4, API 28–36. APK Signature
  Scheme v2 verification passed. SHA-256
  d2449caf17407b49f8220989a776beb842200c92590389113e6b046bbd9a30cd.

### Czech GitHub Pages guide

- Added a static Czech download and help site under docs/ with release
  0.3.0-rc.1, installation and quick-start steps, gestures, layers, colour,
  project saving, transparent export and troubleshooting.
- Captured three unmodified screenshots directly from the published APK on
  the isolated API 35 emulator. The demonstration uses the owner's public
  PSD-derived photo and B.png tracing in a temporary editable project.
  The original assets and app code were preserved.
- Verified the desktop and narrow mobile layouts with local Chromium.
  GitHub Pages uses main /docs; the APK is linked from its existing
  checksum-verified release. Direct implementation and verification under
  Tokebako, with no delegated work or model escalation.

## 2026-12-20 — M3 reliability passes, rc.2

- No new product milestone or open issue was present. Continued the existing
  M3 acceptance checks with three narrow passes.
- Project saving now preflights the aggregate raster snapshot memory and
  canvas dimensions against the reader's limits before rendering or touching
  the destination. Failed reads recycle any decoded partial layer stack.
  A transformed/cropped round-trip test compares actual composited pixels
  and restores a known viewport point, colour and tool. An oversized
  snapshot regression checks that an existing destination survives failure.
- Pencil/eraser offset distance and direction now persist independently of
  the picker defaults. Long-press picker source/size controls consistently
  activate the eyedropper and show the selected source. Hex input requires
  six ASCII RGB digits; an invalid long-press override remains consumed
  without applying or changing the slot.
- Project identity now checks declared MIME, filename extension and ZIP
  signature. A corrupted file named .tracerr is treated as a damaged project;
  archives with generic provider filenames still open. Existing PNG imports
  remain supported.
- Direct implementation and shell/Gradle/emulator checks under Tokebako;
  no delegation or stronger-model escalation. API 35 tests passed 20 after
  persistence checks, 21 after settings/colour changes and 22 with project
  type identification. Final debug build and lint passed. No handset
  installation, autosave, history persistence or new painting scope.
- APK 0.3.0-rc.2, versionCode 5, v2 signature verified with the same signing
  certificate as rc.1. SHA-256
  6b3ac5d7c2763de314c61123b1ee9fdd9649a9c3d8ab57c7ec925059f23b650e.
- Final APK SAF smoke check: empty-canvas Open cancellation, dirty
  replacement Cancel, cancelled Save As, failed replacement with a
  deliberately corrupted project, and successful dirty Save followed by
  Open. The original document and dirty state survived the cancelled and
  failed operations; successful Save cleared the checkpoint warning.
  The Czech Pages download link tracks rc.2.

## 2026-12-20 — post-M3 B43–B46, v0.4.0-rc.1

- Pulled owner brief 792dcb2. Retrieved the new 640 × 640 RGBA icon from
  Teneichan over SSH and preserved it in assets/tracerr-icon-new.png.
  Resampled with Lanczos to 48/72/96/144/192 px, retaining the alpha channel,
  and replaced all Android launcher densities and the Czech site icon.
  The prior icon and drawing fixtures are retained. The prescribed phone
  screenshot folder contained only an unrelated May screenshot; used the
  written handset feedback and actual emulator captures for this pass.
- B43: rounded charcoal menus and dialogs, paired bounds/resize fields,
  compact layer rows with selected highlight and eye/lock icons, fixed
  layer-action/opacity/PNG/Add footer, and scrolling layer list. Settings
  Tools/Gestures/New photo tabs retain preferences; directions use compact
  choices. Personal and photo swatches are visible before opening a
  separate custom HSV/hex view. Cancel discards a draft, Presets returns
  with the preview available for explicit long-press slot override, and
  Apply colour chooses it. Safe insets and dynamic panel heights preserve
  the canvas anchor; landscape and keyboard may require body scrolling.
- B44: sampling keeps the actual mapped 1/3/5-pixel outline. A contrasting
  fixed screen-space eyedropper points to its corner and detached locator
  marks aid subpixel targets. The loupe remains aligned to the sampled
  region; no changes to the averaged colour or gesture arbitration.
- B45: on import/reopen and explicit Regenerate, sample at most 128 × 128
  source pixels from the inverse-mapped current canvas region. Reject
  transparent and out-of-canvas pixel centers, weight by alpha, and group
  into 16 × 16 × 16 RGB bins; choose an actual sampled pixel nearest each
  weighted bin mean. Rank up to eight distinct candidates by minimum RGB
  distance from chosen swatches times the fourth root of population weight,
  enforcing minimum separation of 28 RGB units. Black/white are fixed.
  Low-colour/missing-photo cases use fewer swatches. Bounded grid sampling
  is approximate for very narrow or highly transformed regions, and
  dominant colours may omit small accents. Import and regenerate run on
  the existing I/O executor. Personal overrides, colour and history stay
  independent.
- B46: bucket fills only an unlocked, selected, completely transparent
  layer. All retained pixels are checked, including off-canvas content;
  existing bitmap rows are scanned without allocating a second raster.
  Fill uses current bounds and opaque drawing RGB, resets placement to
  the canvas origin, respects allocation limits, and restores the old
  raster/placement in one undo. Layer flags and PNG composition remain
  independent. File menu now says Export PNG.
- Tokebako: direct bounded implementation, shell work, tests and release.
  No subagent or Astra escalation, and repository agent configuration
  unchanged. All 22 baseline tests passed after B43, 23 after B44, 24 after
  B45, 26 after B46, and 27 after the fixed-footer long-list check. Final
  debug build and lint passed. The Pixel was accessed for icon retrieval
  and screenshot-folder inspection only.
- API 35 1080 × 2400 emulator verified actual project import, rounded
  layers and colour panels, photo palette regeneration, selection of white,
  Add layer/Fill layer/reorder, portrait keyboard layout, landscape layer
  footer, Settings tabs, and the paired Canvas bounds dialog. Real handset
  ergonomics, palette usefulness, and performance on large blank layers
  remain pending. Czech Pages screenshots are updated from the release.
- APK versionCode 6, signature v2 verified. SHA-256
  06de2bf4a3bdaac127277ef4c1e44e7eccd3d1c85a9e17001c3bd473374cb574.
- Additional final UI checks: landscape hex keyboard kept the panel header
  and RGB field visible; closing the keyboard restores all custom controls.
  A live picker capture showed the fixed eyedropper and detached tiny-region
  locator plus pixel loupe, and release returned to Pencil. Landscape
  long lists and the palette can scroll when height is constrained.

## 2026-12-20 — larger brush/offset limits, v0.4.0-rc.2

- Raised drawing and independent eyedropper offset limits from 96 to 200 dp,
  and pencil/eraser diameter limits from 64 to 200 document pixels.
  Unified input validation, preference restoration, drag clamping and
  preview-buffer sizing around the same limits.
- All 28 API 35 tests passed, including 199/200-pixel exact preview
  comparisons at rotated views, maximum brush dab/erase, clipped stroke
  cancellation and undo, and persisted near-maximum offsets. Build and
  lint passed; final versioned APK was rebuilt and all tests rerun.
  Continuous long-stroke latency at 200 px remains a handset check.
- Added a proposal in brainstorm.md §9e for future scanline contiguous
  fill with separately adjustable gap closure and optional drawing-layer
  boundary references. No flood filling implementation in this release.
  Direct Tokebako workflow, no delegation or stronger model.
- APK versionCode 7, v2 signature verified. SHA-256
  5f2c68f1627553687840e1e8d595d731d72e824aa311e3248c9a54bf8a015b3b.

## v0.5.0-rc.1 — B47 contiguous bucket fill

- Owner authorized implementation of the prior gap-closure proposal. Added
  a dedicated lower-toolbar bucket with current colour and shared drawing
  offset. Tap/drag to aim, release to request one fill. Multitouch navigation,
  shortcut behavior and ongoing-stroke cancellation are preserved. Long
  press or the Gap control opens persisted 0–20 document-pixel gap closure
  and reference source choices. Existing whole-layer Fill is retained.
- Selected-layer source matches exact document-aligned RGBA at full layer
  opacity (transparent pixels equivalent). Visible drawing source composites
  visible drawing layers with their opacity and excludes the base-photo
  identity; export inclusion and locks do not affect reference boundaries.
  Fill modifies only the selected visible unlocked target.
- Four-connected scanline flood traverses a temporary byte mask. Closing the
  barrier uses square morphology with a (g+1)-pixel kernel, implemented as
  four running-sum passes over the matching-region mask. The original
  nonmatching pixels stay protected. The value is approximate on diagonal
  and irregular contours and can block narrow passages. Zero is ordinary
  flood fill. Full colour-tolerance controls and full region preview remain
  possible future refinements.
- Background computation checks cancellation, stages an ordinary raster,
  and commits on the UI thread only while the revision, bounds and target
  still agree. Only changed runs are written. Existing aligned raster and
  straight source are copied/reused where possible; for transformed targets
  nearest-neighbour baking retains the union of off-canvas and current
  bounds. A single history entry restores previous raster and placement.
  Working memory is checked and the span stack grows within the remaining
  budget; an oversized/complex fill fails without touching the document.
- Direct implementation and checks under Tokebako. No delegated sessions
  or Astra escalation. All 28 prior tests passed; 33 after the initial
  bucket pass, 34 including randomized comparison to a four-connected
  reference, and 35 after the megapixel case. Covered exact regions, 0–3 px
  gap closure, locked sources, photo exclusion, cancellation and stale
  preparation, transformed/cropped target retention, gestures, undo/redo
  and project round trip. Final debug build and lint passed.
- API 35 actual UI opened a test project with a five-pixel gap. Gap 0
  filled the connected exterior; undo and gap 6 contained the fill while
  the black contour and its gap remained intact. Verified settings, source
  selection, compact toolbar, release-to-fill and current-app screenshot
  for the Czech guide. Actual handset and very large/complex fill latency
  remain pending.
- APK versionCode 8, v2 signature verified. SHA-256
  8a559c5d6847bfca903cab2daf42a1e7ba1c9062361fa3e6f1f4bd31998aaef7.

### v0.5.0-rc.2 — drag-adjustable bucket gap

- The lower-toolbar Gap readout uses the same horizontal gesture as brush
  size: one gap pixel per 5 dp of motion, clamped to 0–20. The label changes
  live, release persists the value, and multitouch or cancellation restores
  the old value. A tap still opens bucket options; eyedropper tap behavior
  is retained. No fill or history edit is created by the adjustment.
- Shared the existing brush-size gesture implementation and preserved its
  live preview and exact-entry tap. Direct implementation under Tokebako.
- All 36 API 35 tests passed, including real control dispatch testing of
  live updates, persistence, bounds, cancellation, tap settings and no edit.
  An emulator touch smoke test dragged Gap 6 to 12 and back to 6.
  Build, lint and APK signature verification passed.
- APK versionCode 9, SHA-256
  3b5ec209c1fad555de9acfb1587ec74867a1a0196cc9baebba2f6a57b7ccc4cc.

## v0.6.0-rc.1 — B48–B52 tracing workflow (2026-12-21)

- The owner confirmed the drag-adjustable bucket gap and authorized the new
  usability passes through B52. B53 selection remains deferred.
- B48 (`e045e59`): eight distinct opaque recent colours in app-local
  preferences, updated on applied colours and meaningful drawing/fill use.
  Long-press the toolbar swatch to swap with the previous distinct colour.
  Personal presets and project colour restoration remain independent.
- B50 (`a8e9d89`): hold the photo shortcut to see the original alone at full
  display opacity; release, Back, pause or interruption restores normal
  compositing. Normal tap retains the visibility toggle. Inspection leaves
  artwork, metadata, history and viewport unchanged.
- B51 (`9efa041`): hold a layer eye for temporary solo, switch targets or
  exit by repeating the gesture, Exit solo or dismissing Layers. Duplication
  copies the editable raster and placement, inherits opacity, visibility,
  lock and export flags, selects the copy above the original, and retains
  only the original photo identity. Immutable straight-alpha source data can
  be shared safely. Undo/redo restores the layer stack in one step.
- B49 (`6f30a0c`): 55 ms coalescing/debounce with a single cancellable
  background fill worker. Render the prepared replacement raster with actual
  layer opacity and reuse it on release. Show working/unchanged feedback;
  release can finish a pending computation. Seed/settings/revision checks
  discard outdated candidates; multitouch cancels the aim. History and
  document-changing controls are gated while background reads finish.
  Allocation limits remain; if preview preparation fails, release can retry.
  Large and complex fills may take longer than the gesture.
- B52 (`26aad5b`): optional Settings → Gestures pixel grid, off by default,
  enabled visually at 10 screen pixels per document pixel. Draw visible
  document-edge segments with contrasting screen-thickness strokes and the
  existing viewport transform. Grid is a canvas overlay only, suppressed
  during crop, transform and inspection.
- Direct Tokebako workflow for repository inspection, implementation,
  deterministic builds, testing, docs and release. No delegation or stronger
  model escalation. Incremental API 35 regression counts: 37, 38, 40, 41,
  42 respectively. Existing 36 tests retained; new tests cover recent
  colours, inspection rendering/restoration, duplicate independence and
  round trip, exact candidate compositing, cancelled/changed seed and
  release, grid threshold and rotated alignment. On-device touch ergonomics,
  large-fill preview latency, solo visibility and grid readability remain
  owner checks.
- APK versionCode 10, v2 signature verified. SHA-256
  052a025316a9d4f5beaf95e0d5a90613db00836701cf5d0b387600d862ebf265.
- Final versioned debug APK: build, lint and all 42 API 35 tests passed.
  Emulator UI opened the gap-demo project, held the bucket in the inner
  region with gap 6, showed the exact red region and Bucket preview badge,
  then released to commit the same region with Undo enabled. Updated the
  Czech help screenshot with the live preview.

### v0.6.0-rc.2 — pixel-grid navigation refinement

- Owner confirmed B48–B52 worked well but noticed zoom slowdown when the
  grid covered too many visible document pixels. Raise its minimum visible
  scale from 10 to 24 screen pixels per document pixel (roughly one sixth
  of the previous visible pixel count at the threshold on the same screen).
  Skip the grid entirely during multifinger navigation; release or cancel
  restores it automatically at qualifying zoom. Exact rotated grid edges
  and default-off preference are preserved.
- Extended the existing rendered-grid regression test to check moderate
  zoom, navigation suppression and restoration both on release and cancel.
  All 42 API 35 instrumentation tests, debug build and lint passed.
  Handset frame rate and preferred threshold await owner feedback.
- Direct Tokebako work, no agents or reasoning escalation. Updated README,
  brainstorm and Czech guide. Selection B53 remains deferred.
- APK versionCode 11, v2 signature verified. SHA-256
  8cbb51ee72700b02b3c6d5b9d2a85632f95bc04038a7506761266a2631fc32d3.
