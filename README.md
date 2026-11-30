# FuseHide 1.235

- **Version:** `1.235`
- **VersionCode:** `235`
- **Commit:** [`515eee9`](https://github.com/XiaoTong6666/FuseHide/commit/515eee971f29cca5a1be51d2957f7e4735c2daa1)
- **Build time:** `6m 26s`
- **SHA256:** `89cd96a6e413f1da412a473a1e18900b04f497950a6b0e4aea4b414e51198f3a`

## Message

```text
fix(zygisk): use emulated TLS for manually loaded modules, Meow #136

Zygisk 模块及其静态链接的 Dobby 统一使用 emulated TLS，避免自定义加载器未正确处理原生 ELF TLS 重定位而在加载回调中跳转到无效地址。链接后检查 PT_TLS 及相关重定位，防止不兼容的 TLS 再次进入发布产物。保留 libfusehide.so 的常规 Bionic TLS 模式。

```
