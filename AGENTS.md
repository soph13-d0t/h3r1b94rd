# Repository notes for agents

Android keyboard (HeliBoard fork). Kotlin + Jetpack Compose settings UI, NDK for the JNI dictionary code.

## Build and test

```bash
export JAVA_HOME=/home/openhands/jdk21
export PATH=$JAVA_HOME/bin:/usr/local/bin:/usr/bin:/bin
export ANDROID_HOME=/home/openhands/android-sdk   # also set sdk.dir in local.properties
./gradlew :app:assembleDebug          # APK, ~4 min from clean
./gradlew :app:testRunTestsUnitTest   # Robolectric unit tests, ~2 min
```

Non-standard test task name: the unit test task is `testRunTestsUnitTest` (not `testDebugUnitTest`).

`XLinkTest` hits the network and fails intermittently when an external host returns 5xx. Re-run
that single test before assuming a regression: `--tests 'helium314.keyboard.XLinkTest'`.

### NDK gotcha

If Gradle fails with `A problem occurred starting process 'command '/opt/android-sdk/ndk/.../ndk-build''`,
the build directory holds an NDK path from an older environment. The path is cached inside
`app/build` (CXX intermediates), so `rm -rf app/build` fixes it. The required NDK version is
declared in `app/build.gradle.kts` (`ndkVersion`) and installs with
`sdkmanager "ndk;<version>"`.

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
