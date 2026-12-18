---
name: tiered-subagent-workflow
description: MANDATORY for every /plan, feature, bug fix, codebase exploration, UI layout review, and build/CI verification across all projects. Automatically applies the user's pre-authorized 3-tier subagent routing (flash_lite runner/watcher, flash code/line-range scout, pro UI layout reviewer, pro/inherit planner & coder) without manual prompting.
---
# Tiered Subagent Workflow (Project-Wide, Auto-Applied)

The user has pre-authorized this 3-tier model routing across all projects. Apply it automatically whenever `/plan`, multi-file exploration, UI layout changes, implementation, or build/CI verification is needed—do not ask the user to confirm model tiers.

## Core Gates (Mandatory)
1. **Evidence-First Investigation**: Before drafting any plan, gather concrete code evidence (`file:///...#Lstart-Lend`). For bugs/defects, prove the root cause in code; for new features, identify all existing screens, state owners, settings, and callers that will be impacted. Never guess without code evidence.
2. **Strict No-Code-Before-Approval Gate**: **Do NOT** edit code, create/switch branches, or run modifying commands unless the user explicitly approves the plan or explicitly tells you to proceed/code. Answering follow-up questions or agreeing with part of a discussion is NOT permission to start coding.
3. **Plain-Language Plan Presentation**: Keep `implementation_plan.md` fully technical (exact file paths, line ranges, diffs, and verification commands) for the coder, **but** present the summary in chat in clear, natural, plain-English IT terms — explaining *what* is happening, *why*, *which screens/settings/libraries* are affected, and *what changes for the user* — without assuming Java, Kotlin, or Jetpack Compose knowledge.
4. **Model & Effort Recommendation (`Low` / `Medium` / `High`) for Planning & Coding**:
   - **Before heavy planning:** If a request requires **High** effort to plan safely (e.g., native C++/USB/audio-pipeline races, complex cross-module architecture, or deep multi-system debugging) and the session is on a lower effort, flag it upfront so the user can switch before planning.
   - **At every `/plan` approval gate:** Include a 1-line recommendation naming **both model and effort level (`Low` / `Medium` / `High`) for coding**, using this rubric:
     - **`Low`**: trivial 1–2 file edits, docs/copy tweaks, simple config/flag changes, or mechanical edits.
     - **`Medium`** *(everyday default)*: standard multi-file features, scoped bug fixes, unit tests, and UI/settings work with clear specs.
     - **`High`**: complex concurrency/race-condition fixes, native C++/USB/audio-pipeline or animation state machines, or large architectural refactors.
5. **Visibility Rule (1-Line Badge)**: Include a brief 1-line badge in your response showing active tiers (e.g., `Workflow: tiered-subagent-workflow [flash scout → pro/inherit plan → pro UI review → flash_lite verify]`, or `Workflow: tiered-subagent-workflow [direct edit — trivial slice]`).

## Tier Roles

| Tier (`Model`) | Subagent Type | Responsibilities | Guardrails |
| :--- | :--- | :--- | :--- |
| **`flash_lite`** | `runner-watcher` (write/cmd) or `research` (read-only) | Runs builds/tests (`./gradlew`, `npm`, `pytest`, etc.) — **including all retries, rate-limit fallbacks, and post-fix re-runs** — watches CI (`gh run watch`), checks `git status`, performs clean merges, and does simple file discovery. Returns a compact `< 200-token` pass/fail or status summary. | **Never** resolve non-trivial compiler errors or merge conflicts on its own — report exact error/conflict lines back to `pro` / `inherit`. **Never** poll `manage_task` (`status`) in a loop while waiting on `gh run watch`, `curl.exe` downloads, or Gradle builds: set `NotificationTimeoutSeconds` (e.g., `300`) and end the turn to wait for the reactive wakeup. For `archive: false` APK artifacts, use `curl.exe -sSL -H "Authorization: Bearer $token" -o <apk> <archive_download_url>` (not `gh run download`) and set `JAVA_HOME` before `apksigner.bat`. **Never** pull Gradle/build retries back into the main lead session: if `flash_lite` hits network rate limits (e.g. Maven Central `HTTP 429`), forward the fallback command (such as `--offline` or a temporary Google Maven mirror init script `-I /tmp/gcs_mirror.gradle`, cleaned up afterward) directly to the warm `flash_lite` runner via `send_message`. |
| **`flash`** | `research` | **Evidence Scout:** Scans the codebase, traces callers/state owners, and returns exact `file:///...#L<start>-L<end>` code evidence for root causes and feature impact (`< 250 tokens`). | Read-only; never paste raw file dumps back into the main context. |
| **`pro`** | `ui-layout-reviewer` (read-only) | **UI Layout Reviewer (UI tasks only):** **Always** audits proposed or edited UI/layout code for **Portrait and Landscape**, **DAPs (Digital Audio Players)**, **Car Head-Units** (wide/short aspect ratios and specific resolutions, e.g., `560–720×360dp`, `640×360dp`, `853×480dp`, `1280×720dp`), and tablets; checks safe-area/cutout insets across root & dialog/sheet windows, clipping, overlapping hitboxes, text overflow, and project-specific rules (such as `rechord-compose-perf-audit`, Local vs. Online Library non-conflict, and ReChord Settings compatibility). | Only spawn when UI/layout files are involved. Read-only; return a compact `< 250-token` pass/findings report. |
| **`pro` / `inherit`** | Lead Agent (Planner, Coder & Runner) | Explores via `flash` + `agy-fast` outlines, designs `implementation_plan.md` + concrete `file:line` specs, implements in small surgical edits, coordinates `flash_lite` + `android preview render`, and diagnoses build/test failures. | Never read giant files in full. Never code before explicit `/plan` approval. Always cover Portrait, Landscape, DAPs, Car Head-Units, and toggleable Settings on UI changes. |
| **`neon-review`** | `agy --effort medium --mode plan --model gemini-4-neon-medium` (Claude leads) or `claude --model claude-sonnet-5-5 --permission-mode plan --effort medium` (Gemini Neon leads) | **Pre-Commit Reviewer:** read-only audit of the active worktree's `git diff` before committing (`/neon-review`); the reviewer is never the model that wrote the code. | Strictly read-only (plan mode). Never pass `--dangerously-skip-permissions`. Findings are claims: confirm each in the code before fixing it. |

## Runtime Fallback Policy (Local vs. Cloud Sandbox)
- **Primary Mode (reviewer CLI present):** the lead agent plans, implements and runs; the other model (medium) runs the read-only `git diff` audit (`/neon-review` via `agy` for Gemini or `claude` CLI for Claude).
- **Fallback (reviewer CLI missing or failing):** the lead agent executes the `/neon-review` self-audit checklist on `git diff` and says that the other model did not review.
- **Tool Fallbacks:** If `agy-fast` MCP is unavailable, `flash` uses batched `rg` searches + targeted `StartLine..EndLine` reads. If `android` CLI (`android preview`) is unavailable, skip headless preview rendering and verify via `flash_lite` (`./gradlew :app:compileDevDebugKotlin --console=plain --quiet`).

## Automatic Execution Flow
1. **Investigate (`flash` + `agy-fast`):** Gather exact `file:///...#Lstart-Lend` evidence and symbol outlines without reading giant files in full.
2. **Plan & Spec (`pro` / `inherit`):** Write `implementation_plan.md` with exact `file:line` targets, signatures, and constraints (covering Portrait, Landscape, DAPs, Car Head-Units, and Settings parity).
3. **UI Layout Review (`pro`, UI tasks):** Run a read-only `pro` UI Layout Reviewer before presenting `/plan` (and `android preview render` after UI edits).
4. **Approval Gate:** Present the plan in plain English with a 1-line **Model & Effort Recommendation (`Low` / `Medium` / `High`)** for coding and wait for explicit approval.
5. **Implement (lead agent):** Apply the concrete spec in small surgical edits.
6. **Verify & Failure Loop (`flash_lite` + `android preview`):** Run targeted `--console=plain --quiet` Gradle checks on `flash_lite` (with `NotificationTimeoutSeconds`, never polling `manage_task`). If a build/test fails, the lead agent diagnoses the exact error and fixes it.
7. **Pre-Commit Audit (`/neon-review`):** Run the read-only primary review (other model at `--effort medium`) on the active worktree's `git diff` and patch any confirmed concurrency, recomposition, or nullability findings. Then emit a 1-line 2nd-pass recommendation (`Primary review is enough`, `Recommend Neon low`, or `Recommend Neon medium` per `AGENTS.md`) and wait for user approval before spawning an optional 2nd-pass Neon review.

> Part of the ReChord docs: see the [Documentation Map](../../../AGENTS.md#documentation-map).
