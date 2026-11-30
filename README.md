# FuseHide 1.225

- **Version:** `1.225`
- **VersionCode:** `225`
- **Commit:** [`d458642`](https://github.com/XiaoTong6666/FuseHide/commit/d458642ea7c7ca7088e14397dc086856471e109b)
- **Build time:** `5m 12s`
- **SHA256:** `6a63e7c0a4d8f48285d3f60e73efe8e66e97af3a50bdee35083ea63fcb42f71f`

## Message

```text
refactor(runtime): serialize config reloads and guard initialization, Meow

统一 Java Runtime 的启动与广播注册生命周期，限制重复初始化，跟踪注册所有权并在失败时回滚。

通过单工作线程和请求代际串行处理配置更新，合并等待中的请求，拒绝过期回调，保留配置快照、解锁重试及实际生效确认语义。

补充 Application 获取兜底与广播请求清理，保持 JNI ABI 和 Native FUSE 策略不变。

```
