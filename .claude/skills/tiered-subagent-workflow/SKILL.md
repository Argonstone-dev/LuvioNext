---
name: tiered-subagent-workflow
description: Use for planning, features, bug fixes, codebase exploration, UI layout review and build/CI verification in ReChord. Applies the project's helper-agent workflow as adapted for Claude Code.
---
# Tiered Workflow (Claude Code)

Read `.agents/skills/tiered-subagent-workflow/SKILL.md` for the gates and flow. Where it differs from this file or from the "Claude Code" section of `CLAUDE.md`, those win.

| In the original | In Claude Code |
|---|---|
| Gemini lead (planner and runner) | You: plan, write all code, verify |
| `flash_lite` runner | `gradle-ci-scout` agent |
| `flash` search scout | `search-scout` agent, for broad searches only; look up known files yourself |
| `pro` UI Layout Reviewer | `ui-layout-reviewer` agent |
| Coder delegation (`task --write`) | Not used: you write all code |
| Pre-commit `review` | `/neon-review` (Gemini Neon medium via `agy`) |
| `/plan`, `implementation_plan.md` | Plan mode and its plan file |
| `manage_task`, `NotificationTimeoutSeconds` | Background commands; you are notified when they finish |
| `agy-fast` | Grep, Glob and targeted Read |
| Model recommendation (Hydrogen / Neon) | Omit |

Gates that still apply: evidence before a plan, no code before approval, plain-English summaries in chat.
