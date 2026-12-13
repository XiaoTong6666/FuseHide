# FuseHide 1.242

- **Version:** `1.242`
- **VersionCode:** `242`
- **Commit:** [`16365fb`](https://github.com/XiaoTong6666/FuseHide/commit/16365fbf2322950b7e5f60abb3eb05933a3aeae2)
- **Build time:** `4m 02s`
- **SHA256:** `b5e79383e439523c28daad3463fa5987f0687845d83ee3d611486500ba4baf9f`

## Message

```text
feat(ui): restart MediaProvider from FuseHide, Meow

把模块管理器 action 改成直接拉起 FuseHide，把原先依赖 root shell 的 MediaProvider 重启入口迁到主页顶栏，让 miuix 和 m3e 共用同一套操作入口喵（轻轻收好旧脚本）

通过签名权限保护的动态 receiver 将重启请求交给已注入的 MediaProvider，并由 libfusehide.so 结束当前进程；使用一次性 PendingIntent 回执、旧 PID 记录和状态探测确认新进程真正恢复，避免固定延时造成竞态喵（认真盯住新的 PID）

收紧注入进程的 receiver 注册语义，区分导出入口与 framework 保护广播，并为旧 Android 保留兼容路径而不把自定义 receiver 静默暴露出去，同时补齐重启入口的本地化文案喵（把权限边界理顺）

```
