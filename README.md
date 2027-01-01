# KDE Connect Android with Shizuku clipboard sync

[简体中文](README.zh-CN.md)

This unofficial fork builds on [KDE Connect Android 1.37.8](https://invent.kde.org/network/kdeconnect-android/-/tree/v1.37.8)
(`68aa8b7c`) and Shoukaku39's earlier Shizuku clipboard work. It requires Android
7.0 or later.

## What this fork adds to upstream

- Automatic background clipboard sync on Android 10+ through Shizuku. When Android
  denies the app a background clipboard read, a privileged Shizuku user service
  reads the clipboard and sends it back to KDE Connect.
- AIDL interfaces connecting the clipboard monitor service to the app, plus the
  Shizuku dependencies, provider, permission handling, and startup initialization.
- Integration with upstream's Kotlin clipboard listener, including propagation of
  Android's sensitive-clipboard flag so the existing privacy preference still applies.
- Image clipboard sync with peers that advertise `kdeconnect.clipboard.file`.
  Images up to 50 MiB are copied into the app cache. Received images can be
  pasted into apps that accept image URIs. Local file and content URIs are
  filtered from clipboard text. The sensitive-clipboard preference also
  applies to automatic image transfers.
- When Shizuku runs as root, a helper reads the clipboard as Android's shell
  user (UID 2000). This avoids a root caller mismatch on Android 17. The
  device must support launching a shell process with `su 2000` in this mode.

## Enable clipboard sync

Start Shizuku, open **KDE Connect (Shizuku)** and respond to Android's startup
prompts. Grant Shizuku access when asked. To retry, open **Settings → Request
Shizuku permission**. If Shizuku has blocked prompts, allow the app in its
authorized apps list. Enable the clipboard plugin on both paired devices.

On Android 12 and later, open **Settings → Hide clipboard access messages**
to silence “Shell pasted from your clipboard” during sync. Android's **Show
clipboard access** setting affects **all apps in this profile**. With Shizuku
connected, confirm **Hide for all apps** to change it. Otherwise the row opens
Android's privacy settings. The change survives uninstalling KDE Connect.
To restore messages, turn off the switch in KDE Connect or turn on **Show
clipboard access** in Android's privacy settings.

The normal KDE Connect features are retained. The existing READ_LOGS clipboard
path remains available as a fallback when Shizuku is unavailable or unauthorized;
the app does not need READ_LOGS permission when the Shizuku service is used.

Compared with the earlier Shizuku fork, this implementation uses a dedicated
Shizuku user service and AIDL callbacks for privileged clipboard reads. The
privileged service streams image clips to the app as file descriptors, so
background image sync does not depend on the app holding clipboard focus.

## Downloads

KDE's [1.37.8 release](fastlane/metadata/android/en-US/changelogs/13708.txt)
adds a black theme and fixes remote filesystem access. To upgrade from this
fork's 1.37.0 build, install the 1.37.8 APK signed with the same key over the
existing app. This keeps your paired devices and settings.

Starting with 1.37.0 this fork uses its own application ID,
`org.kde.kdeconnect_tp.shizuku`, so Google Play won't offer official KDE Connect
updates for it. It installs alongside the official app or older fork releases.
When moving from the old application ID, pair your devices again and grant
permissions to the new installation.

### Earlier releases

[Download the signed 1.36.0 APK from GitHub](https://github.com/Batestinha/kdeconnect-android-shizuku/releases/tag/v1.36.0-shizuku-clipboard).
Checksums and build information are included with the release.

Earlier builds are also available on [Codeberg](https://codeberg.org/steadying/kdeconnect-android-shizuku/releases).

## Build

With JDK 25 and Android SDK 37 installed, run the following command.

```sh
./gradlew --no-daemon --console=plain assembleDebug assembleRelease lintDebug testDebugUnitTest
```

Sign the release APK under `build/outputs/apk/release/` with the same private
key for each release to allow in-place updates.

The debug APK is generated at `build/outputs/apk/debug/kdeconnect-android-debug.apk`.
It uses `org.kde.kdeconnect_tp.shizuku.debug` and the repository's existing debug signing key.

## GitHub Actions

The Android build workflow runs tests and uploads reports and an APK. Pull
requests and the `community-patches` branch build unsigned releases. To sign
trusted builds of `silent-edition` and version tags, configure the repository
secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.
Without a keystore, the APK stays unsigned. Pushing a `v*` tag with signing
configured prepares a draft release for review.

## Credits

- KDE for upstream KDE Connect.
- Shoukaku39 for the original Shizuku-enabled fork.
- Genxster1998 for image clipboard sync and build automation.
- Vee Dev (fantasy467) for the root-mode fix, CI and Chinese documentation.

See [community patches](community_patches.md) for the source commits and integration decisions.
