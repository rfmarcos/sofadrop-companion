# Building Sofadrop Companion

This guide covers building and testing Sofadrop Companion from source.

## Requirements

* **JDK 17** (source/target compatibility and Kotlin `jvmTarget` are Java 17).
* **Android SDK** with **Platform 36** (`compileSdk` and `targetSdk` are 36).
* No separate Gradle install: the wrapper (`gradle/wrapper/gradle-wrapper.properties`) uses Gradle 9.4.1.
* Toolchain versions are declared in `gradle/libs.versions.toml`: AGP 9.2.0, Kotlin 2.3.21, `minSdk` 26.

The Android SDK location is read from `sdk.dir` in `local.properties` (or the `ANDROID_HOME` / `ANDROID_SDK_ROOT` environment variables). Android Studio creates `local.properties` automatically; otherwise create it in the repository root:

```properties
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
```

`local.properties` is git-ignored. Never commit it or your signing keys.

## Release signing

`app/build.gradle.kts` reads these optional properties from the repository-root `local.properties` to create the `release` signing config:

| Property | Meaning |
|---|---|
| `release.storeFile` | Path to the keystore file. Resolved relative to the `app/` module directory unless it is an absolute path. |
| `release.storePassword` | Keystore password. |
| `release.keyAlias` | Key alias inside the keystore. |
| `release.keyPassword` | Key password. |

The `release` signing config is only created when `release.storeFile` is present. Without it, `assembleRelease` still builds (minified) but produces an unsigned APK.

## Building

From the repository root (PowerShell on Windows):

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
.\gradlew.bat testDebugUnitTest
```

On macOS/Linux use `./gradlew` instead.

Outputs:

* Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
* Release APK: `app/build/outputs/apk/release/app-release.apk`

Useful variants:

* `.\gradlew.bat test` runs all unit tests (equivalent to `testDebugUnitTest` here; there is only one debug test variant).
* `.\gradlew.bat installDebug` installs the debug APK on a connected device/emulator.
* `.\gradlew.bat clean` removes build outputs.

`gradle.properties` enables Gradle's configuration cache and parallel builds.

## Tests

Unit tests live in `app/src/test/java/com/rfmarcos/sofadrop/companion/` and run on the JVM with JUnit 4:

* `CompanionLogicTest` — device detection, Accessibility service list handling, reserved keys, shortcut scope, Fire OS 8 Ambient replacement cooldown/filtering, timeout threshold, DreamService sorting, setup commands.
* `OnboardingStateTest` — onboarding flow, step navigation and per-mode routing.
* `ReleaseReadyTest` — updater version comparison and APK asset selection, shortcut conflicts and short/long press plans, diagnostics report formatting.
* `WirelessPairingTest` — pairing code validation, form parsing, route token checks, mDNS packet parsing, loopback pairing web server, port scanning helpers and ADB TLS probing.

There are no instrumented (Android device) tests.

## Versioning

`versionCode`, `versionName`, `appId`, `compileSdk`, `targetSdk` and `minSdk` are defined in `gradle/libs.versions.toml`. Bump `versionCode` and `versionName` there for a release. The in-app updater (`Updater.kt`) compares the installed `versionName` with the GitHub latest release `tag_name` (stripping a leading `v`) and installs the first `.apk` asset in that release.

## R8 / ProGuard

Release builds enable shrinking and obfuscation:

* `isMinifyEnabled = true` and `isShrinkResources = true`.
* Default rules: `proguard-android-optimize.txt` plus `app/proguard-rules.pro`, which keeps classes that use JNI or reflection:
  * `org.conscrypt.**` (TLS for ADB pairing)
  * `org.bouncycastle.**` (certificate generation)
  * `io.github.muntashirakon.adb.**` (libadb-android)
* `packaging.resources.excludes` drops duplicate Bouncy Castle / OSGi `META-INF` entries.

Smoke-test a release APK on a device before shipping, especially Google TV QR pairing and on-TV self-ADB setup: R8 problems usually only surface at runtime.

## Dependencies

Declared in `gradle/libs.versions.toml` and used in `app/build.gradle.kts`:

* `androidx.core`, `androidx.appcompat`
* `com.google.zxing:core` (QR generation)
* `com.github.MuntashirAkon:libadb-android` (from JitPack; repository declared in `settings.gradle.kts`)
* `org.conscrypt:conscrypt-android`
* `org.bouncycastle:bcprov-jdk15on` and `bcpkix-jdk15on`
* `junit:junit` (unit tests only)

`settings.gradle.kts` uses `FAIL_ON_PROJECT_REPOS` with `mavenCentral()`, `google()` and JitPack.
