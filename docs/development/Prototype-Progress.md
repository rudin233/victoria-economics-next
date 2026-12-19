# 综合原型进度
- 0.1 负责人确认实机通过。2fb0654，PR #4，基线 origin/main 7c97293。本地 clean build、Python 2 测试、diff --check 通过。
- 当前 0.2，下一步接通 LDLib2 窗口。0.3～0.6、部署和实机待办。

- PR #4 的 Windows、Ubuntu 构建 50271021195 均通过，合并 d52a5a5。恢复时核对 origin/main。0.2 首次 build 发现入口构造期依赖 ModList，改至 FML 公共初始化。

- 0.2 五页窗口、刷新、确认、V 与 /vep ui 接通。修复后 gradlew build 成功（core、persistence 测试复用，NeoForge 重新运行）。GUI 实机待验。下一步 0.3 自由创业。

- 0.2 提交 02f86b2，综合 Draft PR #5。0.3 已接创业、设备产权与资金记账，下一步接位置校验、生产和回归。

- 0.2 双平台 CI 50457941800 成功。0.3 完成登录拨款、创业、实地设备、失效冻结及衰退。gradlew build、PrototypeTest（含重启、越权及幂等）及 diff 检查通过，真实放置事件待验。下一步 0.4 多行业。
