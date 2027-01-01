# KDE Connect（Shizuku 版）

[English](README.md) · 简体中文

本项目是 [KDE Connect Android 1.37.8](https://invent.kde.org/network/kdeconnect-android/-/tree/v1.37.8) 的非官方分支，基于 KDE 上游提交 `68aa8b7c` 和 Shoukaku39 的 Shizuku 剪贴板补丁。最低支持 Android 7.0。

## 安装与授权

KDE [1.37.8 版本](fastlane/metadata/android/en-US/changelogs/13708.txt) 新增了纯黑主题，并修复了远程文件系统访问问题。已安装本分支 1.37.0 的用户可以用相同密钥签名的 1.37.8 APK 覆盖安装，保留已配对的设备和设置。

应用名称为 **KDE Connect (Shizuku)**，包名为 `org.kde.kdeconnect_tp.shizuku`。它可以和官方版本或使用旧包名的版本同时安装。首次使用新包名的版本时，需要重新配对设备并授予权限。

1. 启动 Shizuku，打开 KDE Connect (Shizuku)，完成 Android 的权限提示。
2. 在 Shizuku 弹窗中允许访问。若之前拒绝或关闭了弹窗，可在设置中点击 **Request Shizuku permission** 重新申请。如果 Shizuku 已禁止弹窗，请在其授权应用列表中手动允许访问。
3. 在两台已配对的设备上启用剪贴板插件。

## 剪贴板同步

- 在 Android 10 及以上系统中，应用可通过 Shizuku 用户服务在后台读取剪贴板。使用 Shizuku 时无需授予 `READ_LOGS`。当 Shizuku 不可用时，仍可使用原有的 `READ_LOGS` 备用方案。
- 在 Android 12 及以上系统中，打开 **设置 → 隐藏剪贴板访问提示**，即可隐藏同步时 Shell 读取剪贴板的提示。此设置会影响**当前用户的所有应用**，卸载 KDE Connect 后仍然有效。连接 Shizuku 后，点击 **为所有应用隐藏** 进行确认。未连接时，该选项会打开 Android 隐私设置。要恢复提示，请关闭此开关，或在 Android 隐私设置中开启 **显示剪贴板访问提示**。
- 在 Root 模式下，通过 `su 2000` 和 `app_process` 以 shell 身份读取剪贴板，避免 Android 17 上以 Root 身份调用剪贴板服务时出现身份不匹配的问题。
- 支持与声明 `kdeconnect.clipboard.file` 能力的设备同步图片，单张图片最大为 50 MiB。收到的图片保存在应用缓存中，可粘贴到支持图片的应用。自动同步会遵守跳过敏感内容的设置。
- 在“关于”页面底部可查看并复制当前应用的包名。

## 构建

安装 JDK 25 和 Android SDK 37 后运行以下命令。

```sh
./gradlew --no-daemon --console=plain assembleDebug assembleRelease lintDebug testDebugUnitTest
```

发布版 APK 位于 `build/outputs/apk/release/`，请使用同一私钥签名以支持覆盖安装。调试版位于 `build/outputs/apk/debug/`，包名为 `org.kde.kdeconnect_tp.shizuku.debug`。

感谢 KDE、Shoukaku39、Genxster1998 和 Vee Dev（fantasy467）。参见[社区补丁记录](community_patches.md)。
