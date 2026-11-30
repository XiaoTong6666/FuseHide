# FuseHide 1.224

- **Version:** `1.224`
- **VersionCode:** `224`
- **Commit:** [`f5141f6`](https://github.com/XiaoTong6666/FuseHide/commit/f5141f66c302fd098394a43456d7e40e0d5736a4)
- **Build time:** `5m 44s`
- **SHA256:** `81fdb077964277e5717e47bea89b65ad10a46badbbcd9d05c76bbd9c0451933c`

## Message

```text
refactor(runtime): share injected Java runtime, Meow

抽取 MediaProviderRuntime 和 ConfigReloadHelper，统一 LSPosed 与 Zygisk 的广播、配置加载和重试逻辑，保留宿主入口及 JNI ABI。

```
