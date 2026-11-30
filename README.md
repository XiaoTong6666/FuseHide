# FuseHide 1.235

- **Version:** `1.235`
- **VersionCode:** `235`
- **Commit:** [`ebdaeb1`](https://github.com/XiaoTong6666/FuseHide/commit/ebdaeb1f28edc9633f751a168c5c29272f815533)
- **Build time:** `6m 46s`
- **SHA256:** `57438518c52aad3be3d3ef972aed02b232fb6a4888207d3a28a3dd545ca0093b`

## Message

```text
fix(zygisk): work around broken ELF TLS loaders, Meow #136

某些半吊子的 Zygisk 自定义 linker 连 ARM64 TLSDESC 的基本调用约定都不遵守，寄存器乱改，模块还在运行就敢把它依赖的 TLS resolver 和运行时一并销毁。自己连 ELF TLS 都没实现明白，却要让正常使用 thread_local 的模块替这种烂摊子买单。

被迫对 Zygisk 模块及其静态链接的 Dobby 启用 emulated TLS，并在链接后强制检查 PT_TLS 和相关重定位，给这些残缺的 ELF 加载器擦屁股。由 Bionic 正常加载的 libfusehide.so 保留原生 ELF TLS，没必要为了这种错误实现糟蹋正常路径。

```
