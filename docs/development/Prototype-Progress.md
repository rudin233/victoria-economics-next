# 综合原型进度

当前为综合交付。源码分支 `prototype/integrated-0.6`，持续 PR [#5](https://github.com/rudin233/victoria-economics-next/pull/5)。仅 0.1 已合并，综合版等待负责人集中试玩和单独合并授权。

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
