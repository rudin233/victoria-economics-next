# 综合原型进度

当前进入[玩法创意探索](../design/VE-Gameplay-Mechanics-Design-Principles.md)。0.12 的六个提交已通过 [PR #6](https://github.com/rudin233/victoria-economics-next/pull/6) 保留历史合并至 main（156ffe7），原分支 prototype/integrated-0.12 保留。[合并前 CI](https://github.com/rudin233/victoria-economics-next/actions/runs/50489370839) Windows 和 Ubuntu 均通过。

合并授权仅覆盖归档。0.12 视觉与 GUI Scale、多人联机、YAWP 保护、设备及区块重载均未登记为通过，仍待人工实测。[F0 人工联合验收](../testing/F0-finance-acceptance.md)仍延期。保留旧实例、数据库、[实验报告与数据](../testing/prototype-012/README.md)和测试。下一步评估[玩法候选](../research/gameplay/Mechanics-Backlog.md)。

## 第一轮## 第一轮归档

| 阶段 | 完成与提交 | Windows / Ubuntu CI 运行编号 |
|---|---|---|
| 0.1 | 负责人确认实机通过，2fb0654，PR #4 合并 d52a5a5 | 50271021195 双通过 |
| 0.2 | 02f86b2，LDLib2 五页窗口和 V，修复构造时未初始化的 ModList | 50457941800 双通过 |
| 0.3 | 0e8659e，创业、安装位置、闲置和重启冻结 | 50458412231 双通过 |
| 0.4 | 8216419，实体产业链、结算与设备制造 | 50458658045 双通过 |
| 0.5 | 43a8585，三地交易和在途 | 50458861124 Windows 首轮 100 边界采样超时，第二次双通过 |
| 0.6 | f07d47f，发行、股东同意、撮合、组合及三日实验 | 50459450322 双通过 |

- 各阶段 gradlew build 和 diff 检查通过。0.6 将 100 边界性能样本的等待上限单独改为 30 秒，生产时间和断言不变。交付修订加强全企业对账、人数与扩产测试、旧库保护和窗口联测。最新提交 CI 查 [PR 检查页](https://github.com/rudin233/victoria-economics-next/pull/5/checks)。
- 本地 clean build --no-build-cache 全部 31 个任务执行。128 项 JVM、2 项 Python 通过。检查 JAR 完整性、三份内嵌依赖、166 对翻译键和客户端类型隔离。安装到 modpack/run/prototype-integrated-{client,server}，复核绑定、身份文件、双端依赖和同包 SHA-256 `64e6dc19e97ce0dc693e01aeeca52aeff48096c2c7eea2dca5cf3c219fcd3278`。未复制旧世界、数据库或 EULA。
- 待人工验证 [启动、GUI Scale、联机授权、设备与 YAWP、重启](../testing/Prototype-Integrated.md)。库存压力、低流动性、失效设备上的用工冻结和原版标志替换为已知风险。未启动任何游戏进程。
- 恢复入口为本文件、git status -sb、git log 和 #5 最新检查。下一步按指南手动开服，记录实测反馈。


## 第二轮
负责人初步试玩 0.6 可正常游玩，按钮及整体布局基本可接受，右上和右侧信息难读。未确认全部专项通过。#5 末次双端 CI 50460038560 成功，保留历史合并 cdaa157。现用 prototype/integrated-0.12。

- 0.7 完成屏幕与字体自适应、独立库隔离、经营日统计。PrototypeTest 和 EconomyFormTest 通过。视觉待实测，下一步为计划及同价竞争。

- 0.7 为 9fcba7f，持续 PR #6。0.8 新增三种模式、备料及现金底线。表单与原型回归通过，四轮同价各售 60，降至成本以下的下一轮优先成交。下一步为分层消费。

- 0.8 为 237db35。0.9 分层消费、满足率和资金约束通过原型及表单回归，取暖煤成交 3 单位并按成交价扣款。下一步为设备衰退实验与批次失效。

- 0.9 为 f04ecb1。0.10 设备退出、失效结算及衰退测试通过。默认曲线每十轮开工一次时，第 180 轮仍有 5%，延长至 200 轮实测归零。下一步为治理及交接。

- 0.10 为 4eb2b78。0.11 快照表决、增发与分红提案、任免和披露范围通过原型及表单回归。收购、重复投票拒绝、跨重启交接、撤权后拒绝已测。下一步为地区经营及综合实验。

- 0.11 为 a3c6967，已核对 #6，0.7 至 0.11 的 Windows 及 Ubuntu 均通过。继续跨区经营、实验和部署。

- 0.12 已实现地区比较、自动补料、资本品运输和设备迁移。跨区补料、迁移幂等、在途拒绝、重启安装实测通过。180 日 Manual Driver 压力组运行中，另设 15 日按成本报价对照组。

- 180 日压力组与 15 日成本报价对照均已完成。每日检查，180 日共 10800 轮，压力组第 6 日起支出为零，平原积压面包 92 件。证据保存在 docs/testing/prototype-012/。增量表单、跨区资本品与原型回归通过。下一步清洁构建与部署核验。

- 0.12 交付提交 6358ad9，前五个里程碑 CI 50470182655、50470387602、50470490746、50470675412、50470904136 双通过。最终 CI 以 #6 检查页为准。
- 本地 clean build --no-build-cache 执行 31 任务，JVM 7 + 106 + 26 全通过，无跳过。Python 部署测试 2 项通过。231 对翻译，JAR 嵌套三库与客户端引用检查通过。finance 双端安装及身份、绑定复核完成，SHA-256 为 3210a37feaf28bf8f9124f9ceaebcaf1d0cb3195dbe929e755f79f817c02100a。
- 待补验时按[试玩指南](../testing/Prototype-012.md)集中实测。未启动游戏。旧实例不迁移，位置重验、经济停滞和低流动性仍需关注。[实验记录](../testing/prototype-012/README.md)。
