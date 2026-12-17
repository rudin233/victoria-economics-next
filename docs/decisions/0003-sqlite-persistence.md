# ADR-003：SQLite 连接、事务及开发期 Schema

- **状态** Accepted
- **记录日期** 2026-12-10
- **依据** [持久化设计与开发阶段修订](../architecture/VE-Persistence-Design-v1.0.md)

## 连接与事务

每个独立服务端世界使用其存档根下的 `victoria_economics/ve-economy.sqlite`，同一存档的主世界、殖民地维度与地图世代共享该账本。单线程执行器创建、使用和关闭写连接，写队列可积压 64 个命令。读查询最多并发四个，每次打开物理只读连接并启用 `query_only`，同一回调内共享一个短快照。连接验证外键、5000 毫秒 busy timeout 和 FULL，写连接启用 WAL。

核心仅引用 `TransactionRunner`。持久化模块按回调绑定轻量 Unit of Work，Repository 只使用带参数的查询及更新操作。SQLite 事务控制通过 JDBC 执行 `BEGIN IMMEDIATE`、`COMMIT` 和 `ROLLBACK`。Xerial 的 JDBC `commit()` 会开始下一事务，显式控制使本次提交与下次加锁分别发生。提交结果不明或回滚失败时隔离写连接，并在账本旁记录 `.quarantined` 标记。标记会阻止重启，负责人须离线核实持久状态后才能移除。标记写入失败会附在原异常上，当前实例仍停止受理。

## Schema、备份与恢复

开发阶段按当前 SQL 结构初始化新文件。既有文件通过完整性、外键和当前 Schema 指纹校验后继续使用。数据库故障和兼容性错误均保留原文件。开发期结构变化需要重建时，由负责人停机后保留旧文件及关联文件，再用空路径启动。正式运营前另行设计历史兼容策略。

M2.1-A 沿用显式 Schema 清单登记 Territory 的区域、逻辑空间实例及历史关联。几何、实际物理绑定和 Mining 世代状态由各自权威来源提供，账本只持久化 Territory 身份、世代引用及登记关系。旧 Schema 仍按现有规则拒绝并保留。

一致性快照与恢复采用 `VACUUM INTO`，先写同目录候选文件并验证完整性、外键和 Schema，再发布到新目标。恢复在停机时执行，保留源快照与旧账本。

## 驱动与验证

Xerial SQLite JDBC 3.53.4.0 从版本目录取得，保留内嵌原生库及许可证。开发和发布分别使用 ModDevGradle 的 `additionalRuntimeClasspath` 与 `jarJar`，游戏已有 SLF4J 不另行打包。自动化覆盖真实 SQLite 文件、崩溃子进程及从发布包提取的模块路径。负责人在 INIT-08 确认独立服务端发布 JAR 加载及游戏内数据库初始化、正常关闭和同世界重启保留。
