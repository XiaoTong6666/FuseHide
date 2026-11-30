# FuseHide 1.227

- **Version:** `1.227`
- **VersionCode:** `227`
- **Commit:** [`c2067e2`](https://github.com/XiaoTong6666/FuseHide/commit/c2067e21256c0e8290f988c5b3b3c17abf1ff9fe)
- **Build time:** `6m 23s`
- **SHA256:** `a8fa760302cf2af4ef01328d303cacdf20db35e65f9e7c844c2385e6d7f54f4f`

## Message

```text
feat(zygisk): validate x64 backups and prioritize loader callbacks, Meow

更新 Dobby 子模块，启用 x64 严格 Backup 验证及独立的指令同步能力。区分同步加载和 observer 来源，在已拦截的目标库加载期间推迟轮询初始化。

加载事件不作为独占执行凭证，保留 x64 REQUIRE_CONCURRENT_SAFE 检查。

```
