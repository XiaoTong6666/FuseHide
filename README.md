# FuseHide 1.232

- **Version:** `1.232`
- **VersionCode:** `232`
- **Commit:** [`b7a83e6`](https://github.com/XiaoTong6666/FuseHide/commit/b7a83e6f291d12aae6ac42f5d30da017894bbfcf)
- **Build time:** `5m 08s`
- **SHA256:** `59647408e59fa96c01239a4762453f6ab98a44fc1bc5ec21038e2b69723e3b95`

## Message

```text
fix(config): keep snapshots consistent and retry persistence, Meow

从同一份 Native 配置读取完整快照，避免多个 JNI getter 跨代际组合数据。在配置 worker 中有限重试快照持久化，不重复发布 Native 配置；被覆盖的 pending 请求返回 superseded。

```
