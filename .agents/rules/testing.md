---
trigger: glob
globs: "**/*Test.kt, **/res/values*/strings.xml"
---
# Testing & Localization Rules

- **Test Stack:** Use JUnit 4 (`junit:junit:4.13.2`), `kotlin.test`, `kotlinx-coroutines-test`, and `okhttp3:mockwebserver` for HTTP/add-on protocol tests. Add focused unit tests for new logic.
- **Targeted Runs:** Run single-class or single-test Gradle filters via the `flash_lite` Build Scout instead of full-project test suites during iteration.
- **Locale String Sync:** Whenever adding or renaming user-facing keys in `app/src/main/res/values/strings.xml`, update all 20 Android `values*/strings.xml` catalogs and verify with `LocaleStringsTest`.
- **End-to-End Emulator Verification & Full-APK ART Verifier:** Whenever a whole user-facing feature or giant UI file (`MainActivity`, `NowPlayingScreen`, `AlternateNowPlaying`, `SettingsSheet`) is changed, install `devDebug` on the Android emulator (`rechord_api36`), run `adb shell cmd package compile -m verify -f com.argon.luvionxt.preview` and confirm zero `Verification error` lines in `dex2oat` logs (catches `VerifyError` across every class in the APK in ~10s), run `DexRegisterBudgetTest`, and test key online/offline flows live with visual inspection before declaring work complete. **Always launch the emulator visibly (never `-no-window` / headless unless the user explicitly asks)** and leave it visible on screen so the user can see every test live.

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
