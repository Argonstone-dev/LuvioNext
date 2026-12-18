# ReChord Gemini Instructions

Follow [AGENTS.md](AGENTS.md) (its Documentation Map links every doc, rule and workflow) for the project map, token-safe build commands, hard guardrails, and subagent delegation policy.
Scoped domain rules live in `.agents/rules/` and load automatically by file glob.

- **Start here:** the [Documentation Map](AGENTS.md#documentation-map) in `AGENTS.md` links every doc, rule, workflow and helper agent. Everything you need is under `AGENTS.md`, `.agents/` and `docs/`.
- **Ignore `.claude/` and `CLAUDE.md`:** they are Claude-only adapters that point back to `.agents/`.
- **When you are the reviewer** (Claude wrote the change): follow [neon-review](.agents/workflows/neon-review.md) — read-only, use only `read_file`, review one area file from `.agents/scripts/review-diff.sh` per call, report findings with `file:line`, a failure scenario and a severity, and never edit files.
