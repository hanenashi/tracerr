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
