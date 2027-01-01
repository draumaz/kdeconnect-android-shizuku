# KDE Connect Android with Shizuku clipboard sync

This unofficial fork is based on KDE Connect Android 1.37.0, including upstream
master commit `4de397e2`, and builds on Shoukaku39's earlier Shizuku clipboard work.

## What this fork adds to upstream

- Automatic background clipboard sync on Android 10+ through Shizuku. When Android
  denies the app a background clipboard read, a privileged Shizuku user service
  reads the clipboard and sends it back to KDE Connect.
- AIDL interfaces connecting the clipboard monitor service to the app, plus the
  Shizuku dependencies, provider, permission handling, and startup initialization.
- Integration with upstream's Kotlin clipboard listener, including propagation of
  Android's sensitive-clipboard flag so the existing privacy preference still applies.
- Image clipboard sync. Copying an image (for example a screenshot or a picture in
  Chrome) sends the image bytes with the `kdeconnect.clipboard.file` packet, the
  same protocol used by KDE Connect for the desktop. Received images are stored in
  the app cache and placed on the Android clipboard as a `content://` URI, so
  pasting works in any app. Device-local `content://` URIs are never synced as
  clipboard text, which also removes the clipboard echo loop where a desktop
  client sent the URI back to the phone. The remote client must advertise the
  `kdeconnect.clipboard.file` capability; otherwise images are skipped.

The normal KDE Connect features are retained. The existing READ_LOGS clipboard
path remains available as a fallback when Shizuku is unavailable or unauthorized;
the app does not need READ_LOGS permission when the Shizuku service is used.

Compared with the earlier Shizuku fork, this implementation uses a dedicated
Shizuku user service and AIDL callbacks for privileged clipboard reads. The
privileged service streams image clips to the app as file descriptors, so
background image sync does not depend on the app holding clipboard focus.

## 1.36.0 release

Upstream master `3c2706a1` is merged while preserving the Shizuku clipboard service
and READ_LOGS fallback. This includes the 1.36.0 release, connection and pairing
fixes, file-transfer and remote-input improvements, Kotlin migrations, and updated
build dependencies. The 1.36.0 APK uses the same signing key as 1.35.14 and can
update that release in place.

## Downloads

Starting with 1.37.0 this fork uses its own application ID,
`org.kde.kdeconnect_tp.shizuku`, so Google Play won't offer official KDE Connect
updates for it. It installs alongside the official app or older fork releases.
Pair devices again and grant permissions to the new installation.

### Earlier releases

[Download the signed 1.36.0 APK from GitHub](https://github.com/Batestinha/kdeconnect-android-shizuku/releases/tag/v1.36.0-shizuku-clipboard).
Checksums and build information are included with the release.

Earlier builds are also available on [Codeberg](https://codeberg.org/steadying/kdeconnect-android-shizuku/releases).

## Build

With a compatible JDK and Android SDK 37 installed, run:

```sh
./gradlew --no-daemon --console=plain assembleDebug assembleRelease lintDebug testDebugUnitTest
```

Sign the release APK under `build/outputs/apk/release/` with the same private
key for each release to allow in-place updates.

The debug APK is generated at `build/outputs/apk/debug/kdeconnect-android-debug.apk`.
It uses `org.kde.kdeconnect_tp.shizuku.debug` and the repository's existing debug signing key.

## Credits

- KDE for upstream KDE Connect.
- Shoukaku39 for the original Shizuku-enabled fork.
