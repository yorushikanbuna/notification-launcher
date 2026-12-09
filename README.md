# 通知即开

安卓通知里的正文包含指定关键词时，自动打开选定的应用。支持 Android 8.0 及以上版本。

## 安装和设置

1. 在仓库的 [Releases](https://github.com/yorushikanbuna/notification-launcher/releases/latest) 下载最新版 APK 并安装。
2. 打开「通知即开」，在「系统权限」中开启「通知使用权」。Android 10 及以上还需要开启「显示在其他应用上层」。如果系统提示「受限设置」，在系统的应用信息页右上角找到「允许受限设置」，之后再开通知使用权。具体名称随系统而异。[Android 受限设置说明](https://support.google.com/android/answer/12623953?hl=zh-Hans)
3. 将「通知来源」选为 QQ，在「正文包含」输入 `你好`，再选择要打开的应用，点击「保存规则」。在手机解锁时，用另一个账号发一条包含 `你好` 的 QQ 消息验证。

可以随时改规则，或关闭「启用规则」暂停触发。匹配按包含关系进行，区分大小写。QQ 等来源应用需要开启新消息通知和通知正文预览。如果厂商系统另外限制后台弹出界面，也要在对应权限管理中允许「通知即开」后台启动应用。[Android 后台启动规则](https://developer.android.com/guide/components/activities/background-starts)

使用 TIM 时，在「通知来源」选择 TIM，并确认通知栏能显示消息正文。未触发时重新打开「通知即开」，查看「保存规则」下方的通知处理状态。

Android 8 和 9 会在规则启用且监听已连接时显示「正在后台监听通知规则」，以通知用户后台监听正在运行。关闭「启用规则」会停止这条常驻通知。部分厂商系统还需在系统后台管理中允许「通知即开」和消息来源应用在后台运行。

如果 Android 8 或 9 上已匹配消息，但厂商系统没有切到目标应用，可以通过「系统权限 → 悬浮窗权限（可选）」进入系统授权页排查。系统未提供此授权页时会打开「通知即开」的应用信息。

要在打开目标应用后自动回到桌面，打开「2 分钟后返回桌面」，然后授权「使用情况访问权限」。目标应用在计时结束时仍在前台且屏幕已解锁，才会回到桌面。新的命中通知会重新计时。

规则保存在本机。应用在内存中匹配通知正文，定时结束时在本机判断目标应用是否仍在前台。应用无网络权限。

正式版和调试版可以并装。首次使用正式版时需要重新授权和保存规则。若两个版本都已设置同一条规则，可暂停旧版规则，避免两边同时触发。

## 构建与验证

推送代码后，GitHub Actions 会执行 Android Lint，在 Android 8.1 和 Android 16 模拟器检查通知触发和定时返回桌面，并上传调试 APK。也可在 **Actions → Android APK → Run workflow** 手动构建。

在 **Actions → Android Release → Run workflow** 输入与 `versionName` 对应的 `v` 标签，例如 `v1.0.4`。工作流使用仓库 Actions Secrets `ANDROID_RELEASE_KEYSTORE` 与 `ANDROID_RELEASE_PASSWORD` 签名，在 Android 8.0 和 Android 16 模拟器验证安装启动后发布到 GitHub Releases。更新正式版时须增加 `versionCode` 并沿用签名密钥。
