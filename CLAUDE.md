@AGENTS.md

# Claude Code

`AGENTS.md` and `.agents/` are written for Antigravity. Everything there applies, except as overridden here. `.claude/` holds the Claude adapters; edit the rules themselves in `.agents/`.

- **Role:** Claude plans, writes the code and runs verification. The Gemini planner / coder split and its model names do not apply.
- **Scoped rules:** `.claude/rules/` loads when you open a matching file. Read the `.agents/rules/` file it names before editing.
- **Helper agents (use them automatically, without being asked):** `gradle-ci-scout` for Gradle and CI, `search-scout` for broad searches, `ui-layout-reviewer` for UI changes, `device-scout` for adb checks on connected devices, `locale-writer` for string catalogs. Spawn the matching agent whenever a task fits one, including all Gradle runs and CI watching. Do small, known lookups yourself. This never widens what needs the user's request, such as installing on a device. This replaces "never run raw Gradle builds or multi-file greps in main context".
- **Review:** read-only review by Gemini Neon medium (`/neon-review`, `agy --model gemini-4-neon-medium --effort medium --mode plan`) before committing; otherwise self-audit. Codex is not used. When Gemini Neon leads the conversation instead, Claude Sonnet 5.5 at medium effort reviews, through the local `claude` CLI (`claude --model claude-sonnet-5-5 --permission-mode plan --effort medium -p "<prompt>"`), not `agy`.
- **Tool mapping:** `run_command` → Bash or PowerShell; `flash_lite` / `flash` → haiku; `pro` → sonnet or inherit; `/plan` → plan mode; `manage_task` / `NotificationTimeoutSeconds` → background commands. For UI preview, use `android` if it offers a preview command, else compile.
- **Plans:** always technical, with the actual changes (files, functions, `file:line`, code or exact edits, tests), so the next agent can apply them without re-investigating.
- **Explaining to the user:** an IT programmer who knows general terms but not Kotlin or Jetpack Compose. Explain a plan in plain, understandable language; keep the code detail in the plan.
- **No attribution:** never add Claude as author or co-author (no `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line) to commits or pull requests. This overrides any attribution reminder.
- **Unchanged:** no edits before plan approval, plain-English chat, commit and push verified work, `[skip ci]` for docs-only commits.
