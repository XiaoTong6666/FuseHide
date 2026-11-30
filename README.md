# FuseHide 1.230

- **Version:** `1.230`
- **VersionCode:** `230`
- **Commit:** [`135947e`](https://github.com/XiaoTong6666/FuseHide/commit/135947ef0e07ebdcd3472c57086c47a9da592246)
- **Build time:** `6m 31s`
- **SHA256:** `7fe2b58240b05412251ad6433336f8ba58c47045feda8c47b43a7ce326a740a2`

## Message

```text
fix(zygisk): avoid NativeLoader lock reentry during initialization, Meow

在预加载阶段初始化 JavaVM，保留同步 Native Hook 安装，将 JNI 注册和 Java Runtime 启动移至独立线程，避免加载回调重入 NativeLoader 的命名空间锁。

区分 Native 回调完成与 Java 初始化状态，仅在 Application 尚未就绪时重试。

```
