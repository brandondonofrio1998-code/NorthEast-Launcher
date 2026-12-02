# Release builds

Debug builds (`com.northeast.launcher.debug`) are fine for trying things out. For the TVs you actually
use, install a **signed release build** (`com.northeast.launcher`): it's smaller and faster (R8
shrinking and optimization), and it can be updated in place forever as long as you keep the same key.

## 1. Create your signing key (once)

Keep the key **outside** the project folder. The repo's `.gitignore` also blocks `*.jks`, `*.keystore`
and `keystore.properties`, so they can't be committed by accident.

```bash
mkdir -p ~/keys
keytool -genkeypair -v \
  -keystore ~/keys/northeast-release.jks \
  -alias northeast \
  -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` asks for a keystore password, a key password (pressing Enter reuses the keystore password)
and a name. Any name works; it isn't shown anywhere. `keytool` comes with the JDK that Android Studio
bundles. If your shell can't find it, use
`"/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool"`.

**Back up `northeast-release.jks` and both passwords together** somewhere safe and encrypted (for
example your Proton Drive). If the key is lost, the TVs can't take updates until the app is uninstalled,
which also wipes its settings and app order.

## 2. Point the build at it

```bash
cp keystore.properties.template keystore.properties
```

Edit `keystore.properties` and replace every `[PLACEHOLDER]`:

```properties
storeFile=/Users/<you>/keys/northeast-release.jks
storePassword=[KEYSTORE PASSWORD]
keyAlias=northeast
keyPassword=[KEY PASSWORD]
```

If the file is missing, incomplete, or still has `[PLACEHOLDER]` values, the build still works but the
release APK comes out **unsigned** (`app-release-unsigned.apk`). Gradle prints a warning when that happens.

## 3. Build, check, install

```bash
./gradlew testDebugUnitTest assembleRelease
# → app/build/outputs/apk/release/app-release.apk

# Optional: confirm it's signed with your key
"$ANDROID_HOME"/build-tools/*/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk

adb connect <STICK IP ADDRESS>
adb install -r app/build/outputs/apk/release/app-release.apk
```

Then follow [DEFAULT_LAUNCHER.md](DEFAULT_LAUNCHER.md) to make it the home screen. Use
`--package com.northeast.launcher`, the default, with the helper script.

## Updating later

1. Bump `versionCode` (by 1) and `versionName` in `app/build.gradle.kts`.
2. Either install it yourself (`./gradlew assembleRelease`, then `adb install -r …/app-release.apk`), or
   publish it so TVs with NorthEast Updater install it automatically ([UPDATES.md](UPDATES.md)).
   Settings and app order are kept either way.

`INSTALL_FAILED_UPDATE_INCOMPATIBLE` means the APK was signed with a different key than the installed
copy. See [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## Signing without Android Studio (what the living room TV uses)

You don't need the Android SDK on your computer, only Java. `tools/sign-release.sh` does both steps:

```bash
tools/sign-release.sh new-key ./keys        # once: creates keys/northeast-release.jks + keystore.properties
tools/sign-release.sh sign app-release-unsigned.apk app-release-0.9.1.apk
```

- **The key:** `new-key` generates the password on your computer and writes it only into
  `keystore.properties`; it is never printed.
- **The two downloads:** the unsigned APK and `apksigner.jar` come from the "Debug APK in log" workflow,
  or `apksigner.jar` comes from any Android SDK's `build-tools/<version>/lib/`.
- **The result:** the signed APK is the same as one Gradle signs with the same key. Updates install over it either way.

**Back up `keys/` and `keystore.properties` together**, for example to Proton Drive. Without them,
an update can't install over the current app. You'd have to uninstall it and set it up again; your
setup itself can be saved first with `tools/device.sh export-settings`.

## Measuring speed without your key: the `profile` build

`./gradlew assembleProfile` makes a build with the same optimizations as release (R8, resource
shrinking, not debuggable). It is signed with the local debug key and installs as
`com.northeast.launcher.profile`, alongside any other copy. It's meant only for timing on a real TV:

```bash
adb install -r app/build/outputs/apk/profile/app-profile.apk
adb shell am start -W -n com.northeast.launcher.profile/com.northeast.launcher.MainActivity   # TotalTime
adb shell dumpsys gfxinfo com.northeast.launcher.profile                                      # frame stats
adb uninstall com.northeast.launcher.profile
```

Debug builds are several times slower (about 3.1 s against 0.8 s cold start on the living room TV), so don't judge speed from them.

## What CI does

GitHub Actions never sees your key. On every push it:

- builds an **unsigned** release APK, to catch shrinking/optimization problems, and checks that it
  requests no network permissions;
- on the TV emulator, signs a release build with a **throwaway key generated inside the CI run**,
  installs it, and confirms it starts. That key is discarded with the CI machine.
