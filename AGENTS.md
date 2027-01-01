# Repository notes for agents

Android keyboard (HeliBoard fork). Kotlin + Jetpack Compose settings UI, NDK for the JNI dictionary code.

## Build and test

```bash
export JAVA_HOME=/home/openhands/jdk21
export PATH=$JAVA_HOME/bin:/usr/local/bin:/usr/bin:/bin
export ANDROID_HOME=/home/openhands/android-sdk   # also set sdk.dir in local.properties
./gradlew :app:assembleDebug          # APK, ~70 s clean with warm build cache, ~180 s cold
./gradlew :app:assembleDebugNoMinify  # no R8: ~7 s for a one-file edit, bigger APK
./gradlew :app:testRunTestsUnitTest   # Robolectric unit tests, ~2.5 min
```

Non-standard test task name: the unit test task is `testRunTestsUnitTest` (not `testDebugUnitTest`).

`XLinkTest` hits the network and fails intermittently when an external host returns 5xx. Re-run
that single test before assuming a regression: `--tests 'helium314.keyboard.XLinkTest'`.

### Build speed

`gradle.properties` sets `org.gradle.jvmargs=-Xmx4096m`, `org.gradle.parallel`,
`org.gradle.caching` and the configuration cache. Measured on the 4-core CI box (one Kotlin file
changed between builds): clean `assembleDebug` 179 s → 67 s, incremental 59 s → 23 s,
`assembleDebugNoMinify` incremental 7 s. The 1 GiB heap used previously caused GC thrash; R8 in
the `debug` variant is the dominant cost of an incremental build, which is why the unminified
variant exists for iteration. `touch` alone does not trigger a rebuild — Gradle hashes content.

Toolchain packages (`sdkmanager`): `platform-tools`, `platforms;android-37.2`,
`build-tools;37.0.0`, `ndk;30.0.16248370`; JDK 21 (Temurin) in `$JAVA_HOME`.

Only `/workspace` survives between sessions. The toolchain therefore lives on the workspace volume:
`/workspace/toolchain/{jdk21,android-sdk,gradle-home}` with symlinks
`/home/openhands/{jdk21,android-sdk,.gradle}` pointing at it. After a container reset, recreate the
symlinks (`ln -sfn ...`) instead of downloading the SDK again; `~/.android/debug.keystore` is not
persisted, so regenerate it with `keytool -genkeypair -keystore ~/.android/debug.keystore -storepass
android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname
"CN=Android Debug,O=Android,C=US"` before signing a release APK.

### NDK gotcha

If Gradle fails with `A problem occurred starting process 'command '/opt/android-sdk/ndk/.../ndk-build''`,
the build directory holds an NDK path from an older environment. The path is cached inside
`app/build` (CXX intermediates), so `rm -rf app/build` fixes it. The required NDK version is
declared in `app/build.gradle.kts` (`ndkVersion`) and installs with
`sdkmanager "ndk;<version>"`.

## Releasing

`.github/workflows/release.yml` builds, signs and publishes a GitHub release when a `v*` tag is
pushed. The tag must equal `v` + `versionName` (`v0.0.5` for `versionName = "0.0.5"`), otherwise the
job fails before building. `workflow_dispatch` runs the same job but only uploads the signed APK as
an artifact, which is how to test the signing path.

Required repository secrets: `KEYSTORE_BASE64` (`base64 -w0 debug.keystore`),
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

Bump `versionCode`/`versionName` in `app/build.gradle.kts` before tagging, and update
`apk-dist/index.html` if the in-repo download page is still used.

## Dependency updates

All coordinates are pinned directly in `app/build.gradle.kts` (no version catalog). To find newer
versions, read `maven-metadata.xml` from `https://dl.google.com/android/maven2/<group path>/<artifact>/`
for AndroidX/AGP and `https://repo1.maven.org/maven2/...` for the rest, then filter out
`alpha|beta|rc|eap`. As of the last audit every declared dependency, the Gradle wrapper (9.9.4), AGP
(9.5.3) and Kotlin (2.5.0) were already at the newest stable release.

`robolectric.properties` pins the test SDK; it tracks `compileSdk` (currently 37). The
`coreLibraryDesugaring` dependency was removed because desugaring is not enabled and the only
`java.time` use (`Log.kt`) is guarded by `Build.VERSION.SDK_INT >= O`.

## Layouts

* JSON layout files live in `app/src/main/assets/layouts/<type>/`.
* Parsing: `keyboard/internal/keyboard_parser/floris/` (`TextKeyData`, `KeyData` selectors,
  `KeyCode`, `KeyLabel`). Selector classes are `$`-discriminated (`shift_state_selector`,
  `keyboard_state_selector`, ...).
* Validation used by the settings UI: `latin/utils/LayoutUtilsCustom.checkLayout()` parses with
  `LayoutParser.parseJsonString(strict = true)`, which rejects unknown keys. Only serialize
  selector fields that exist in `KeyData` — e.g. `numpadKeyEnabled` is not supported here.
* Visual layout builder: `settings/layouts/` (`VisualLayoutCodec` = parse/serialize/validate,
  `VisualLayoutEditor` = Compose canvas editor, `VisualLayoutModel` = model + special key presets).
  It is launched from `settings/dialogs/LayoutEditDialog.kt`, which also keeps the plain JSON editor.
* Round-trip guarantee: keys the editor does not understand keep their raw JSON node
  (`VisualKey.rawNode`), so editing one key never rewrites untouched selectors.

## Clipboard

* `latin/ClipboardHistoryManager.kt` owns the history + clipboard suggestion view; `database/ClipboardDao.kt`
  keeps an in-memory `cache` and mirrors it to SQLite.
* Pinned clips (`isPinned`) are protected from `clearHistory()`, size based cleanup and swipe-to-delete.
  Removal APIs take clip ids (`removeEntryById`, `deleteClipById`), not list positions, because the
  display list is grouped into pinned/recent sections (`keyboard/clipboard/ClipboardAdapter.kt`,
  `buildClipboardDisplayItems`).
* Pin management mode (`KeyCode.CLIPBOARD_PIN_MODE`, toolbar key `PIN_CLIPBOARD`) is rendered by the
  `clipboard_pin_mode_bar` in `layout/strip_container.xml`; taps toggle pins instead of pasting.
* Clips the source app marks sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`) and clips copied while a
  password field is focused are never stored in the history.

## Long-press popup settings

* `settings/LongPressPopupSettings.kt` holds the preset/custom orders, the subtype-vs-global resolution
  (`resolveGlobalPopupOrderState`, `resolveLayoutPopupOrderState`) and the preview builder
  (`buildLongPressPreview`, uses the real parser, does not touch preferences).
* `settings/LongPressPopupPreference.kt` is the Compose UI for both the global screen and the per-layout
  subtype screen (`LongPressPopupScope.GLOBAL` / `.LAYOUT`).
* `KeyboardBuilder.setupParams()` reads popup order, hint order, more-keys and secondary locales from the
  built subtype, not from `Settings.getValues()`, so a keyboard can be built for a subtype that is not the
  active one (previews).

## Environment notes

* Gradle needs a JDK with `javac`. The system JDK at `/usr/lib/jvm/java-21-openjdk-amd64` has no compiler,
  which surfaces as `Toolchain installation ... does not provide the required capabilities: [JAVA_COMPILER]`.
  Export `JAVA_HOME=/home/openhands/jdk21` before running Gradle.
* `CharacterIteratorTest.firstGraphemeFails/lastGraphemeFails`, `StringUtilsTest.detectEmojiAtStartFails`
  and `InputLogicTest.insertLetterIntoWordHangulFails` fail in this image because of the ICU data available
  to Robolectric. They fail on unmodified `main` as well, so they are not regressions.

## Compose sliders

* With material3 (1.5.0 here) the `Slider(state = SliderState, onValueChange = ...)` overload does not
  mutate the state itself: the thumb only moves if `onValueChange` writes the new value back
  (`sliderState.value = it`). Passing `{}` makes the slider look dead. Use the value-based
  `Slider(value = …, onValueChange = { value = it }, valueRange = …)` overload instead
  (`settings/dialogs/SliderDialog.kt`, `settings/preferences/KeyboardScalePreference.kt`).
* Preference rows that read a value from `prefs` must also collect
  `(getActivity() as? SettingsActivity)?.prefChanged` to recompose after a change; see
  `SwitchPreference` / `SliderPreference` / `ClipboardRetentionPreference`.

## Dependencies

* Versions are declared inline in `app/build.gradle.kts`; the root `build.gradle.kts` pins AGP and the
  Kotlin plugin. There is no version catalog.
* Check for updates against Google Maven (`.../group-index.xml`, `.../<artifact>/maven-metadata.xml`) and
  Maven Central (`maven-metadata.xml`), not against blog posts: several `androidx` artifacts publish
  alphas that show up as `<latest>` while the newest stable is what we want.
* `jitpack.io` was dropped from the repository list; every declared artifact (including
  `com.github.skydoves:colorpicker-compose`) resolves from `google()` + `mavenCentral()`.
* Known-failing unit tests return early when `BuildConfig.BUILD_TYPE == "runTests"`, so CI
  (`./gradlew testRunTestsUnitTest`) is green while `testDebugUnitTest` still reports the 5 failures
  described above.

## KeliBoard ports

Ported from the KeliBoard fork (`/workspace/project/KeliBoard`, tag `v5.1.0`):

* Cheonjiin: `assets/layouts/main/korean_cheonjiin.json` (+ functional/number row variants) and
  `event/HangulCombiner.kt`; `KeyboardBuilder`/`KeyboardParser` special-case the layout name.
* Clipboard: retention slider with hour/day steps (`settings/preferences/ClipboardRetentionPreference.kt`;
  `ClipboardDao.clearOldClips` treats `121` and `<= 0` as unlimited), single-column history
  (`Settings.PREF_CLIPBOARD_SINGLE_COLUMN`, `clipboardColumnCount`), recent-screenshot suggestions
  (`Settings.PREF_SUGGEST_RECENT_SCREENSHOTS`, MediaStore query + `ContentObserver` in
  `ClipboardHistoryManager`, needs `READ_MEDIA_IMAGES`).
* Themes: `KeyboardTheme.THEME_PURE_BLACK`; colour names come from `settings/screens/ColorLabels.kt`
  (`ColorType.labelRes()` with `res/values*/strings_colors.xml`).
* Toolbar key `ToolbarKey.HIDE_KEYBOARD` maps to `KeyCode.IME_HIDE_UI`; space swipe gained
  `KeyboardActionListener.SwipeAction.TAB` (vertical list only, as upstream).
* Backup/restore: extra zip entries for the personal dictionary (`latin/utils/PersonalDictionaryBackup.kt`),
  clipboard database and typing history; restored files go through
  `settings/preferences/BackupFileTransaction.kt` (snapshot, commit, rollback).
* Not ported: voice dictation (`VoiceScreen.kt`, `WhisperNative`, `app/src/main/jni/whisper`).
