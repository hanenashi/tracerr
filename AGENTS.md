# TRACERR development

Read [brainstorm.md](brainstorm.md) and [development.md](development.md) before
planning changes. Keep work inside the authorized milestone. Preserve the
original PSD and PNG fixtures. Before M1 coding, inspect the fixtures and local
Android toolchain as described in the brief.

## Orchestration

Follow the [Tokebako workflow](https://github.com/hanenashi/tokebako/blob/main/knowhow.md). TRACERR's existing project-local configuration and roles are its baseline.

- Use shell commands directly for searches, file reads, metadata inspection,
  builds, tests, and Git operations. Delegate only when independent
  investigation, implementation, or review earns the extra coordination cost.
- The primary agent owns scope, integration, verification, and Git operations.
  Only the primary may delegate. Keep at most two subagent threads open,
  including completed threads that have yet to be closed.
- Use `tracerr_explorer` for a specific investigation and `tracerr_worker` for
  a bounded change. Give each worker exclusive ownership of its files and an
  acceptance check. Use `tracerr_reviewer` once the relevant diff is stable.
  Keep routine reads and reviews read-only. Close threads after collecting
  their results. Use the configured roles without model overrides in delegated
  sessions. The installed catalog must select V1 to enforce the nesting cap.
- Supply only the relevant paths, milestone constraints, expected result, and
  check to run. Prefer a narrow handoff over a full-transcript fork. Subagents
  work on local code and isolated checks. The primary handles authorized
  device and release operations. Keep simple work on low reasoning. For complex
  engineering, such as raster compositing or gesture-state correctness, use
  `gpt-6.2-astra` at `high` in a separate primary session with delegation
  disabled. From the TRACERR root, run:

  ```sh
  codex --strict-config -m gpt-6.2-astra -c 'model_reasoning_effort="high"' -c agents.enabled=false
  ```
- Check the integrated diff, run the relevant tests, and record decisions,
  results, unverified behavior, and the next step in `development.md`.
  Distinguish automated results from hands-on Android validation.
