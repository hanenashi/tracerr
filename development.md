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
- **Hardware pending**. The debug APK is
  `app/build/outputs/apk/debug/app-debug.apk`, SHA-256
  `2e1058aa2a0104570430c49c2f382fb1d8c5faf52458e0d3a5d85b8a02f60e8a`.
  Run the [real-device acceptance checks](README.md#real-device-acceptance)
  for drawing feel, rotation, offset, responsiveness, and memory before M2.
