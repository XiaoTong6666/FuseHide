# FuseHide 1.250

- **Version:** `1.250`
- **VersionCode:** `250`
- **Commit:** [`ebe569a`](https://github.com/XiaoTong6666/FuseHide/commit/ebe569a0d3bb926b560a6985f2a4c1c54413e467)
- **Build time:** `4m 59s`
- **SHA256:** `52900db6c89c4fbc41014ddf97db076a128bb3eac73ad82701f6b32d2aad8092`

## Message

```text
fix(hooks): rebind ELF context pointers after move, Meow

之前 FileElfContext 被移动进返回的 optional 时，ElfInfo 仍指向已销毁的局部成员，后续文件型 hook 安装会解引用悬空指针喵

现在移动构造会把两个成员指针重新绑定到新对象，保证 ELF 解析上下文在返回后仍然有效喵

```
