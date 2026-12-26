# FuseHide 1.249

- **Version:** `1.249`
- **VersionCode:** `249`
- **Commit:** [`ed525fd`](https://github.com/XiaoTong6666/FuseHide/commit/ed525fd91dd5e5e9306b6df4112af83568d64e24)
- **Build time:** `5m 13s`
- **SHA256:** `00336676f32d6e58c330bffbfa3c0a8b78139b1d4402ae0d8e153aae5d9a98a7`

## Message

```text
fix(hooks): support versioned FUSE session imports, Meow

之前只识别 `_fuse_session_new_317`，遇到 AVD 的 `fuse_session_new_versioned` 就无法安装 Session hook 喵
现在按实际 ELF relocation 汇总两个五参数入口，只有唯一匹配时才安装对应 wrapper，并在日志中注明选中的符号喵

```
