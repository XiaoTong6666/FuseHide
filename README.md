# FuseHide 1.226

- **Version:** `1.226`
- **VersionCode:** `226`
- **Commit:** [`751bdeb`](https://github.com/XiaoTong6666/FuseHide/commit/751bdeb042dff45f71029c6e6a6a27b8d88020be)
- **Build time:** `4m 44s`
- **SHA256:** `49e6ae735f0b18c07e101aead9a580bc655dbf8bd0bd62433d7ba102ee758971`

## Message

```text
refactor(runtime): unify native lifecycle and capability verification, Meow

提取 NativeRuntime，统一 v2/v3 宿主绑定、回调 admission/drain 和能力状态，保留 Native API ABI 及严格 backup 发布协议。

抽取共享 LibraryMonitor，统一目标库识别与 phdr observer 所有权，保留 LSPosed 与 Zygisk 各自的事件来源及 bootstrap。

将注入响应、Hook 安装流程、Session 覆盖、配置发布与缓存失效验证分别报告，避免仅凭初始化或广播成功宣称隐藏已生效。

```
