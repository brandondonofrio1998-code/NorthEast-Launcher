# Automatic updates (NorthEast Updater)

NorthEast itself never goes online. Updates come from a separate, optional app, **NorthEast Updater**
(`com.northeast.updater`, about 60 KB, no screen). It's the only NorthEast app with internet access.

## What it does

- **Once a day,** when the TV is online, it downloads one small text file:
  `https://raw.githubusercontent.com/brandondonofrio1998-code/NorthEast-Launcher/updates/northeast-updates.txt`.
  It lists the newest NorthEast and Updater versions, each with a SHA-256 checksum and a download link.
- **If a newer version is listed** for an app that's already installed, it downloads it and checks it.
  It installs only if all of these pass:
  1. the download came over HTTPS from GitHub (`github.com`, `raw.githubusercontent.com`, or GitHub's
     download hosts), and every redirect was checked;
  2. the file's SHA-256 matches the list;
  3. the package name and version match the list, and the version is newer than what's installed;
  4. it's signed with the NorthEast release key (certificate SHA-256 `8c5101d3…19a25`, pinned in the app)
     and with the same key as the installed app.

  Android then checks the signature itself and refuses any update not signed with the same key.
- **It installs silently** (Android 12 and newer), so nothing pops up on the TV. Your apps, order and settings
  are kept. It updates NorthEast first, then itself.
- **It never installs anything new and never downgrades.** It only updates the two NorthEast apps.

## Privacy

- **What GitHub sees:** your home IP address and a request for that file, once a day per TV, plus the
  download when there's an update.
- **What's sent:** nothing about you, your TV or your apps. The request carries only `User-Agent: NorthEast-Updater`.
- **What it can reach:** the updater's code refuses to contact any other server.
- **Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`,
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION` and `RECEIVE_BOOT_COMPLETED`. CI fails the build if the updater
  asks for anything else, or if the launcher asks for any network permission at all.

## Setting it up on a TV

NorthEast must already be installed with your release key (see [RELEASE.md](RELEASE.md)).

```bash
tools/device.sh -s <TV IP>:5555 install-updater NorthEast-Updater-<version>.apk
```

This does four things:
1. installs the updater and lets it install apps (`appops … REQUEST_INSTALL_PACKAGES allow`);
2. re-installs NorthEast's own APK naming the updater as its installer. Android only allows silent
   updates from an app's installer of record. This is the same version, so settings are kept.
3. marks the updater as used once. It has no screen, so Android would otherwise file it as "never used",
   and jobs from never-used apps don't run. It later settles into "rarely used", which still allows a daily job.
4. schedules the daily check.

## Checking on it

```bash
tools/device.sh updater-status    # versions + the last check's time and result
tools/device.sh updater-check     # check right now (result about a minute later)
adb logcat -s NorthEastUpdater    # details
```

| Status | Meaning |
|---|---|
| `Up to date (launcher 5, updater 2)` | Nothing newer is published. |
| `com.northeast.launcher 0.10.1: installed` | An update was installed. |
| `Check failed: not found` | Nothing published yet, or GitHub briefly served an older copy. The next check will catch it. |
| `…failed (not signed with the NorthEast release key)` | Someone published a file signed with another key. It wasn't installed. |
| `Android asked for confirmation; skipped` | This TV won't allow silent installs, so update with `tools/device.sh install` instead. |

## Publishing an update

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` (and in `updater/build.gradle.kts` if
   the updater changed), push, and let CI pass.
2. Get the unsigned release APKs. Build them with `./gradlew assembleRelease`, or run the
   "Debug APK in log" workflow, which also prints the version numbers.
3. Sign them on your computer:
   `tools/sign-release.sh sign app-release-unsigned.apk NorthEast-<version>.apk`
   (and the same for `updater-release-unsigned.apk`).
4. Publish:
   ```bash
   tools/publish-release.sh NorthEast-<v>.apk <versionCode> <v> NorthEast-Updater-<u>.apk <versionCode> <u>
   ```
   This replaces the `updates` branch with the two APKs and a new `northeast-updates.txt`. TVs install it at
   their next daily check, or straight away with `tools/device.sh updater-check`.

## Turning it off

`adb uninstall com.northeast.updater`, or `tools/device.sh restore --uninstall`, which removes all of
NorthEast. NorthEast keeps working without the updater; you'd just install updates over ADB again.
