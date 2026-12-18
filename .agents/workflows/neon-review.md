---
description: Run git diff in the active worktree and have the other model (Gemini Neon, or Claude Sonnet when Gemini leads) audit the changes in read-only mode before committing
---
# Neon Diff Review Workflow (Worktree-Safe)

Small change: review before committing. Large change or sync: review the whole diff, by area, before the first push, fix the valid findings, then push once. Every reviewer CLI call uses `--effort medium`.

Run `/neon-review` in any active Git worktree before committing:

1. **Inspect active worktree & diff scope** (never assume `main` or `develop`):
   ```powershell
   git branch --show-current; git status --short; git diff --stat
   ```
2. **Verify targeted checks passed** (via `gradle-ci-scout`):
   - `:app:compileDevDebugKotlin --console=plain --quiet`
   - Targeted `:app:testDevDebugUnitTest --tests "<AffectedTest>" --console=plain --quiet`
   - `:tv:compileDevDebugKotlin --console=plain --quiet` (if shared code or `BuildConfig` changed)
   - `LocaleStringsTest` (if `strings.xml` keys changed)
3. **Run the read-only audit with the other model (medium):** run the other model's CLI in plan mode, which cannot edit files. The reviewer is never the model that wrote the code:
   - Claude leads: `agy --model gemini-4-neon-medium --effort medium --mode plan -p "<review prompt>"`
   - Gemini Neon leads: `claude --model claude-sonnet-5-5 --permission-mode plan --effort medium -p "<review prompt>"` (on Windows, if `claude` is not on `PATH`, invoke `& "$env:USERPROFILE\.local\bin\claude.exe"`; do not use `agy` Sonnet due to its small token limit)
   - The prompt names the diff (`git diff` for uncommitted work, or `git diff <base>..HEAD` for committed work), the areas to focus on, and asks for real bugs only, each with `file:line`, a concrete failure scenario and a severity. Always ask the reviewer to verify the **Blast-Radius & Architecture Check** outside the diff: (a) root theme providers + unmodified callers when a shared UI default changes, (b) old literal values when an animation duration/constant changes, (c) sibling screens/menus when a list/sort option changes, and (d) full **Producer → Cache/Schema → Writer → Consumer** ownership (flagging band-aid patches, duplicated parsing/normalization/sort logic across files, I/O mixed into UI composables, asymmetric read/write fields, or unversioned/unscoped caches).
   - Split the diff first: `.agents/scripts/review-diff.sh [base] [out-dir]` writes one `<area>.diff` per area (default base `develop`, output `build/review-diff`, git-ignored) and prints the folder and a ready prompt. Pass that folder with `--add-dir` (or tell your reviewer to read it) and review one area per call.
   - Headless `agy` denies any shell call: tell it in the prompt to use ONLY `read_file`, add folders outside the repo with `--add-dir <dir>`, and keep the prompt under ~30 KB (Windows argument limit); for a large diff, review one area per call.
   - Headless `agy` needs `read_file` and `mcp` allow rules under `permissions.allow` in `~/.gemini/antigravity-cli/settings.json`. Never pass `--dangerously-skip-permissions` to either CLI.
   - **If the reviewer CLI (`agy` or `claude`) is missing, fails or is rate-limited:** do not fail. Run `git diff` and execute this strict self-audit checklist directly:
     - Coroutine cancellation, dispatcher hygiene & race conditions
     - Low-RAM / DAP OOM & GC-churn safety (no copy-on-write `toSet()`/`toMap()` in mutation loops, no unbounded `map { async }` fan-out, streaming disk JSON/lines instead of giant `readText()`/`encodeToString()` strings, explicit `.size(px)` + `rememberCompactArtworkRequest` on list thumbnails, and `trimMemory()` hooks in `BitChordApplication.trimUiCaches()`)
     - `StateFlow` immutability & Compose recomposition stability
     - Nullability & edge-case handling
     - USB DAC bit-perfect and volume rules (saved per-DAC level, else 40% start via `DacMemory`; see [BITPERFECT-ROUTING](../../docs/BITPERFECT-ROUTING.md))
     - `MainActivity.BitChordApp` 64 KB limit, safe-area insets (`ModalBottomSheet`/`Dialog`/`Popup`), and `reduceAnimation`/`reduceDynamicBlur`/Light-Dark theme parity.
     - **Blast-Radius & Architecture Check outside the diff:** root theme providers + unmodified callers on shared UI default changes; grep old literal values on animation/layout constant changes; sibling screens/menus on sort/filter changes; and full Producer → Cache/Schema → Writer → Consumer ownership (no duplicated parsing/normalization/sort copies, I/O inside Compose UI, asymmetric read/write fields, or unversioned/unscoped caches).
4. **Fix confirmed edge cases** and re-run affected targeted tests via `gradle-ci-scout` before committing.
5. **Optional 2nd-Pass Neon Review (Approval-Gated):** After fixing primary review findings, present a 1-line recommendation stating whether the primary review is enough (`Sonnet medium is enough`) or whether to spawn an extra Neon pass (`Recommend Neon low` or `Recommend Neon medium` per the risk rubric in `AGENTS.md`), and **wait for user approval** before spawning it. If approved, run read-only `agy --model gemini-4-neon-<low|medium> --effort <low|medium> --mode plan` on the updated diff, fix valid findings, and re-run targeted tests.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
