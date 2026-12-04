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
