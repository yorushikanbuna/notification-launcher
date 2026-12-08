# 通知即开

安卓通知里的正文包含指定关键词时，自动打开选定的应用。支持 Android 11 及以上版本。

## 安装和设置

1. 在 GitHub 仓库的 **Actions → Android APK** 打开成功的构建，下载 `notification-launcher-debug`，解压并安装 `app-debug.apk`。
2. 打开「通知即开」，在「系统权限」中开启「通知使用权」和「显示在其他应用上层」。在系统列表中选择「通知即开」。如果系统提示「受限设置」，在系统的「通知即开」应用信息页右上角找到「允许受限设置」，之后再开通知使用权。具体名称随系统而异。[Android 受限设置说明](https://support.google.com/android/answer/12623953?hl=zh-Hans)
3. 将「通知来源」选为 QQ，在「正文包含」输入 `你好`，再选择要打开的应用，点击「保存规则」。在手机解锁时，用另一个账号发一条包含 `你好` 的 QQ 消息验证。

可以随时改规则，或关闭「启用规则」暂停触发。匹配按包含关系进行，区分大小写。QQ 等来源应用需要开启新消息通知和通知正文预览。如果厂商系统另外限制后台弹出界面，也要在对应权限管理中允许「通知即开」后台启动应用。[Android 后台启动规则](https://developer.android.com/guide/components/activities/background-starts)

规则保存在本机。应用在内存中匹配通知正文，无网络权限。

## 构建与验证

推送代码后，GitHub Actions 会执行 Android Lint，在 Android 16 模拟器检查通知命中后能否从后台打开目标应用，并上传 APK。也可在 **Actions → Android APK → Run workflow** 手动构建。
