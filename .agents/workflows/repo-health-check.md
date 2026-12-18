---
description: Lightweight flash_lite health check for CI status, fast compile, stray files, and build drift (<=10 lines caveman output)
---
# Repo Health Check (`flash_lite`)

Designed to run on `flash_lite` (on-demand `/repo-health-check` or Desktop App Automation):

1. **Git & Worktree Hygiene:**
   ```powershell
   git branch --show-current; git status --short
   ```
   Flag any stray untracked APKs, scratch files, or unexpected modifications.
2. **Build & Dependency Drift:**
   - Check root `build.gradle.kts` (`bitchordVersionCode`, `bitchordVersionName`, `r8:8.13.23` pin) and `gradle/` (`gradle/libs.versions.toml` is not used; check `gradle-wrapper.properties`).
   - Check recent GitHub Actions status (`gh run list --branch $(git branch --show-current) --limit 3`) **or** run fast targeted compile:
     `.\gradlew.bat :app:compileDevDebugKotlin --console=plain --quiet --build-cache --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx4096m" "-Dkotlin.daemon.jvm.options=-Xmx4096m"`
3. **Output Format (Strict ≤10 lines, caveman-terse):**
   - Branch + clean/dirty count
   - Version (`bitchordVersionName` / `bitchordVersionCode`) + R8 pin intact?
   - CI / compile result (`PASS` or exact `e:` error count)
   - Stray files or action needed (or `None`)

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
