# Community patches

These changes were reviewed against the 1.37.0 Shizuku branch. The two forks
modify the same clipboard service, so their commits were integrated selectively.
Since the KDE 1.37.8 merge, GitHub Actions uses JDK 25 to match the
[upstream Gradle daemon](gradle/gradle-daemon-jvm.properties).

## [Genxster1998](https://github.com/Genxster1998/kdeconnect-android-shizuku)

| Commit | Decision | Details |
| --- | --- | --- |
| [`36f1aa6e`](https://github.com/Genxster1998/kdeconnect-android-shizuku/commit/36f1aa6e5ba2348c72bb6bc2053b4a5f1f426b0f) | Adapted | Image sync for compatible peers. Kept the existing Shizuku prompts and fork-specific provider paths. Added bounded image copies, URI filtering, and stale-transfer checks. |
| [`b984e0c3`](https://github.com/Genxster1998/kdeconnect-android-shizuku/commit/b984e0c35678403d5cf486ba9f55649350b88f99) | Adapted | CI signing uses optional GitHub secrets. Kept the existing development keystore for compatibility with local debug builds. |
| [`beedcc7d`](https://github.com/Genxster1998/kdeconnect-android-shizuku/commit/beedcc7d22db79400726e064baf34c64e163d7a1) | Already included | The upstream side of this merge is our base, `462df8d2`. Used its resolved Android 1.37.0 image code. |
| [`ff841a72`](https://github.com/Genxster1998/kdeconnect-android-shizuku/commit/ff841a727f2a84ae44a670bab23233b11deae919) | Included | Upload unit test reports even when tests fail. |
| [`afccb0bc`](https://github.com/Genxster1998/kdeconnect-android-shizuku/commit/afccb0bc5bc4bfa8e54ecd6bd481aec54522b4d9) | Superseded | Used JDK 21 for GitHub Actions builds and tests on 1.37.0. |

## [fantasy467](https://github.com/fantasy467/kdeconnect-android-shizuku)

| Commit | Decision | Details |
| --- | --- | --- |
| [`4f9be09d`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/4f9be09d528273d38b925338fbf7179802133e9d) | Adapted | Run root-mode reads in a shell-UID helper, debounce log events, and restart the clipboard service at version 8. The helper also supports the image callback. |
| [`f03e2a8d`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/f03e2a8d970d8d0e041f81d5f1ac82c0806107ad) | Adapted | Combined SDK setup, APK artifacts and release handling with the JDK 21 workflow. Signed version tags create a draft for review. |
| [`f41633c0`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/f41633c0a1046b905261743070e68c882b68e617) | Adapted | Provide English and Simplified Chinese documentation for this fork. |
| [`a31b2dad`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/a31b2dad2b0db703de37f1cfb6299baac27aaed9) | Skipped | Retained English as the default and linked the Chinese translation. |
| [`59a47719`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/59a47719d42c2d95e8be22eff28ac2856f0e6659) | Skipped | The payment QR code and sponsor dialog belong to another maintainer. |
| [`802f14dc`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/802f14dc57c863201e42b1883723339fe5ff0005) | Skipped | The release links and signing claims refer to another fork. |
| [`e88edc69`](https://github.com/fantasy467/kdeconnect-android-shizuku/commit/e88edc696683fa219a6339c19c133b18e8f08636) | Skipped | Forwarding issues and comments to Telegram requires a separately authorized destination. |
