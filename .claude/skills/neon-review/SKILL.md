---
name: neon-review
description: Read-only audit of changes in the active worktree before committing, using Gemini Neon (medium) through the Antigravity CLI.
---
# Pre-Commit Diff Review

Follow `.agents/workflows/neon-review.md`, with these Claude Code differences:

0. Large change or sync: review the whole diff by area before the first push, then push once.
1. Run builds and tests through the `gradle-ci-scout` agent.
2. Review (Claude leads here, so Neon reviews): `agy --model gemini-4-neon-medium --effort medium --mode plan -p "<prompt>"` from the repo root, in the background (it can take several minutes). Write its output to a scratchpad file and read that.
3. If `agy` is missing, fails or is rate-limited, run the workflow's self-audit checklist on `git diff` yourself and say that Neon did not review.
4. Treat Neon findings as claims: confirm each in the code before fixing it.
5. Never edit `agy` settings or pass `--dangerously-skip-permissions`; if a permission is denied, tell the user which rule it names.
