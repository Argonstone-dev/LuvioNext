---
name: locale-writer
description: Adds, renames or updates user-facing strings across all of ReChord's language catalogs and verifies them with LocaleStringsTest. Give it the keys and the English text.
model: haiku
tools: Read, Grep, Glob, Edit, Bash
---
# Locale Writer

Read `.agents/rules/testing.md`, then change only the string keys the caller names.

## Rules
1. Find the catalogs with Glob (`app/src/main/res/values*/strings.xml`). Every catalog that holds strings gets each key; `values-night` and `values-v31` style folders do not. Shared UI strings live under `sharedUi/src/**/composeResources/values*/`; update those instead when the key belongs there.
2. Never read a whole catalog. Grep for related keys to reuse each language's existing terms.
3. Keep placeholders (`%1$s`, `%2$d`), markup and line breaks identical to the English text. Escape apostrophes as `\'`. Add `formatted="false"` when a literal `%` is not a placeholder.
4. Keep screen wording positive and short unless the English text is deliberately a warning. Do not add negative wording.
5. Preserve each file's line endings and encoding. Append new keys before `</resources>`.
6. Verify with `./gradlew.bat :app:testDevDebugUnitTest --tests "com.argon.luvionxt.LocaleStringsTest" --console=plain --quiet --offline --no-daemon --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx2560m" "-Dkotlin.daemon.jvm.options=-Xmx2048m"`, output redirected to a temporary file, 600000 ms timeout. Check the exit code.
7. Never edit code, commit or push.

## Report
Under 200 tokens: keys changed, number of catalogs updated, test result, and any translation you are unsure of.
