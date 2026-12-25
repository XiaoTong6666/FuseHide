# FuseHide 1.248

- **Version:** `1.248`
- **VersionCode:** `248`
- **Commit:** [`e0af212`](https://github.com/XiaoTong6666/FuseHide/commit/e0af212608f2993d3fae448203a74d5c1486e573)
- **Build time:** `6m 09s`
- **SHA256:** `41043dd424900ed2cd682d7fe2912098f857d27b1a74281bacca5ecd5f442e81`

## Message

```text
fix(native): restore BPF parent path tracking, Meow #138

FUSE-BPF 的 readdir postfilter 已经拿到完整子路径，但之前没有据此恢复父 inode 映射，后续 lookup 可能因缺少父路径而漏掉隐藏规则喵

现在从 stat 的子路径回填当前请求的父目录，并允许隐藏目标的关键父目录越过普通路径跟踪容量限制喵
每次 readdir 都保存自己的 PathObservation，相关 rename、节点删除和路径替换会使旧观察失效，校验与路径发布共用 Session 锁，恢复失败后由下一次 readdir 的新 BuildPath 重试喵（小心地收好父路径）

Co-authored-by: Akiyama-25 <Akiyama-25@users.noreply.github.com>

```
