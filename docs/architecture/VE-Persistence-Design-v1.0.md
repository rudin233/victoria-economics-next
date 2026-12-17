# Victoria Economics 持久化基础设施设计规范 V1.0

- 状态：INIT-07 实施基线，已纳入负责人确认的开发期 Schema 管理修订
- 日期：2026-12-10
- 上位规范：`docs/design/VE-Server-Design-v1.1.md`（重点 INF-08/09、ARCH-06、ARCH-11～16、8.2～8.4 节）
- 建议存放：`docs/architecture/VE-Persistence-Design-v1.0.md`
- 本文不替换总体设计规范，不改变经济主体、市场、产业等业务规则。

## 1. 参考依据与范围

COCAserver 参考版本：`09c5eae4c049b2d056efe850671db23285cf8128`（2026-12-02）。已读取 `SqliteDatabase`、`PluginBootstrap`、`TownStockRepository`、`WarehouseRepository`、`SettlementService` 的相关源码及 Maven 配置；并非对全部持久化实现的审计。

COCAserver 使用 Xerial SQLite JDBC 3.46.1.0、单实例长期连接、同步锁、WAL、NORMAL、5000ms busy timeout、外键约束及 Connection 回调事务。部分结算共享 Connection，工资支付有独立流程。VE 复用原生 JDBC、Repository、上层决定事务边界的思想，不照搬其读写共用连接、同步锁及 NORMAL 策略。其普通事务嵌套、回滚异常和只读约束等风险来自静态分析，未实际复现。

INIT-07 交付通用数据库能力及测试，不实现经济主体、账户、库存、市场、工业、虚拟人口等业务。不引入 Economy Core 或其他 Minecraft 附属模组，不提前实现通用 Saga、完整经济时钟、领域事件总线或完整撮合引擎。实际业务的幂等键、Outbox 事件结构和跨资源补偿协议留给对应领域。

## 2. 决策总表

| ID | 决策 |
|---|---|
| PERSIST-01 | SQLite + Xerial SQLite JDBC + 原生 SQL，暂不采用 ORM 或连接池。 |
| PERSIST-02 | 每个服务端世界存档使用一个经济账本。存档下的主世界和全部殖民地维度及地图世代共享该数据库和公共经济时间 V1.1。 |
| PERSIST-03 | 单一长期写连接，由权威经济执行线程独占；只读查询采用独立短生命周期连接和有界查询并发。 |
| PERSIST-04 | WAL、synchronous=FULL、foreign_keys=ON；busy_timeout 初始 5000ms，可经测试调整。 |
| PERSIST-05 | 交易决策必须在写事务作用域内读取和重验权威状态；只读查询快照不可直接授权交易。 |
| PERSIST-06 | 应用服务确定事务边界；跨 Repository 操作共享同一 Connection。 |
| PERSIST-07 | 禁止嵌套事务、隐式独立提交及未授权的跨线程事务上下文。 |
| PERSIST-08 | 轻量 Unit of Work，不引入对象追踪、自动脏检查或通用 ORM。 |
| PERSIST-09 | JDBC/SQL 限定于持久化模块，核心依赖业务端口。 |
| PERSIST-10 | 从当前 Schema 定义初始化新库；兼容旧文件继续使用，结构不符或校验失败停止启动。 |
| PERSIST-11 | 仅在已知提交成功后确认业务成功，内存及外部事件不能领先于持久化状态。 |
| PERSIST-12 | 提交或回滚异常导致状态不明确时，隔离连接、停止写入、核实后恢复；禁止盲目重试。 |
| PERSIST-13 | 服务端生命周期管理；初始化和校验成功后才允许经济命令，关闭时先停止受理并收尾。 |
| PERSIST-14 | 一致性备份与可验证恢复，不直接复制正在运行的 WAL 数据库主文件。 |
| PERSIST-15 | 纯 JVM 集成测试使用真实临时 SQLite 文件；故障注入与进程重启测试纳入验收。 |
| PERSIST-16 | 保持单 Mod JAR 部署，验证 JDBC 驱动、原生库和运行时模块加载；实际游戏启动由负责人执行。 |

PERSIST 编号为本规范新增技术决策编号。具体类名、默认超时和目录命名属于授权下的实施选择，可通过 ADR 调整；不得据此自行改变既有业务规则。

## 3. 模块边界与建议组织

- `ve-core`：技术无关的事务业务端口及将来领域 Repository 接口；只在实际需要时创建接口，不预先制造大量空领域包。不得引用 JDBC、SQLite 驱动或 Minecraft 类型。
- `ve-persistence`：连接工厂、数据库生命周期、事务实现、Schema 初始化、只读查询、备份、SQL 错误转换，以及未来的 Repository 实现。对 JDBC 类型的使用限定在该模块内部适配层。
- `ve-neoforge`：组装、服务端生命周期接入、世界目录解析、执行环境与依赖配置；不直接拼接 SQL，不对外泄露 Connection。

连接、事务、Schema 和快照实现放在 `persistence.sqlite`。根包沿用 `com.bbmurloc.victoriaeconomics`。

## 4. 连接与并发

### 4.1 路径和配置

默认建议为当前服务端世界存档下的 `victoria_economics/ve-economy.sqlite`。由 NeoForge 生命周期适配器获取真实世界根目录并注入 Path；纯 Java 模块不依赖游戏 API。测试使用独立临时目录。禁止客户端初始化服务器数据库，禁止使用工作目录作为隐式生产路径。避免网络文件系统和多服务端实例共享同一个账本文件。

路径按服务端存档根解析。逻辑空间实例、地图世代与实际维度分别引用；地图重建须保留必要历史空间身份及其他领域引用。

写连接初始化并验证 WAL、FULL、foreign_keys、busy_timeout 的实际生效值。foreign_keys、busy_timeout 等连接级设置不得只对第一条连接设置。数据库路径、超时及必要的运行信息写入日志，避免敏感数据或完整业务记录进入日志。JDBC 版本在 Version Catalog 锁定，实施时核实 Java 21、NeoForge 及 SQLite 上游维护情况；不必照搬 COCAserver 的驱动版本，也不随意升级其他工具链。

### 4.2 写入与读取

写连接由专用单线程执行环境创建、使用和关闭。启动校验与初始化在同一线程执行。写队列有界，容量不足时拒绝受理。事务内不得等待游戏线程或网络调用，错误线程调用应明确拒绝并测试。

读连接按需开启，使用驱动支持的只读打开方式并辅以 `PRAGMA query_only=ON`，验证写 SQL 实际被拒绝；禁止将可写连接交给报表端。ResultSet、Statement 和 Connection 不逃逸作用域，返回不可变 DTO 或完整数据副本。多条 SQL 需同一快照时明确使用短只读事务。限制查询并发、分页和长读事务，监测 WAL 增长。不要使用并发查询快照直接结算或校验资产余额。

## 5. Transaction Manager / Unit of Work

### 5.1 事务端口

核心只看到技术无关的事务执行能力，例如 `TransactionRunner` 或 `UnitOfWork` 回调及业务 Repository 接口（实际签名由 Codex 结合项目规范实现）。持久化层可以显式向 SQL Repository 内部方法传入同一个 Connection，但核心不能获得 Connection。未来按需组装事务作用域内的 Repository；不提前创建包含所有领域的大型 Repository 容器。

应用服务负责一次原子业务操作的范围。事务开始后读取并检查权威条件，执行变更，必要时记录审计及 Outbox，提交后才返回成功。事务内只允许短时本地计算和数据库操作，不调用外部支付、世界修改、阻塞式网络接口或不可回滚副作用。

### 5.2 事务传播与连接状态

- 第一阶段采用显式外层事务；内部业务函数参与既有作用域，不再次开启事务。重复进入事务入口直接拒绝，且不会提交外层内容。
- Repository 不拥有 commit/rollback 权限。禁止无事务的业务写入。事务上下文仅在当前线程、当前回调内有效，结束后不得复用。
- 使用 JDBC 原生事务；优先验证驱动的 IMMEDIATE 事务模式，必要时使用明确且一致的 JDBC 事务策略。不得混合手写 BEGIN 与驱动自动事务控制造成重复 BEGIN。
- 成功 commit 后恢复连接至已知可用状态。业务拒绝、SQL 或运行时异常时回滚。对于 Error 等异常退出也应尽力安全清理，不吞掉原始异常。
- 如果 rollback 或连接状态恢复失败，保留原始异常并附加清理异常，废弃连接并停止写入；不能通过 setAutoCommit(true) 意外提交残余事务。
- 如果 commit 抛错且实际提交结果不明确，返回明确的未知状态并隔离连接，不能将其当作普通失败自动重放。恢复后依赖持久化操作标识判断结果；本阶段只提供失败分类与基础设施策略，真实业务操作记录由领域实现。
- SQLite BUSY 采用有界等待，不进行无限重试；未开启事务的明确失败与不确定提交区分处理。后续业务重试必须有幂等协议。

### 5.3 内存与事件

默认将数据库作为持久经济状态的权威来源。未提交的修改不得发布给其他线程；提交后的缓存更新异常应使缓存失效并重读，不能重新执行已提交的资金操作。未来重要事件通过同事务 Outbox 持久化后再发布，支持重复投递；当前不预设完整 Outbox 业务表或事件总线，可用测试专用表验证同事务写入。

数据库事务只覆盖同一 SQLite 资源，不覆盖 Minecraft 世界存档、YAWP 或独立经济模组数据库。跨资源操作仍需持久化流程、幂等、恢复/补偿；尚未具备安全协调协议时禁止开放相关业务。M1.5 V1.1 采用经批准的实用型跨资源协议，SQLite 内部原子性保持适用。实体转换默认关闭，隔离验收和故障边界见 [ADR-006](../decisions/0006-practical-item-conversion.md)。

## 6. 开发期 Schema 与 Repository

### 6.1 当前 Schema 定义

SQL 资源位于 `ve-persistence/src/main/resources/db/schema/`，按基础设施或业务领域组织，文件名描述当前结构。每个资源包含一个完整的 SQLite 语句，由显式清单按依赖顺序执行。INIT-07 的生产结构仅包含 Schema 身份表。

只对本次首次创建的文件执行初始化。所有 DDL 与 Schema 身份记录同事务提交。既有文件先通过完整性和外键检查，再核对当前资源及实际 Schema 目录的指纹。兼容库正常重启并保留数据。结构不兼容、数据损坏、初始化异常与连接失败均停止启动，且保留文件供确认。

仅在确认结构变化后，允许负责人在停机的受控开发环境中保留旧库及其相关文件，并用新文件初始化当前结构。启动代码不执行自动重建。正式运营前另行设计历史数据兼容与版本化迁移机制。

### 6.2 Repository 规范

使用 PreparedStatement 和 try-with-resources；动态表名/列名仅允许来自固定受控定义。不得将 SQL 查询结果对象直接交给业务层。业务对象不直接映射数据库连接状态。数据库约束作为最后防线（唯一键、外键、CHECK 等），与领域校验各自负责不同边界。对条件更新检查受影响行数；读取不存在数据应明确表达，不能静默伪造零值或空对象。异常转换保留根因，不记录完整敏感输入。

## 7. 生命周期、备份及恢复

启动顺序：解析世界路径 → 建立专用执行环境 → 打开写连接 → 初始化或校验 Schema 并确认 PRAGMA → 开放持久化服务。失败则关闭已创建资源并停止启动，保留诊断信息。NeoForge 由独立服务端生命周期事件组装。Minecraft 主线程仅在启动和关闭时有界等待，运行期维护在数据库执行线程上进行。

关闭顺序：停止受理新命令 → 停止调度及新查询 → 在限定条件下完成/明确取消已受理任务 → 关闭读连接 → 由所有者关闭写连接及 executor。不能将未完成操作报告为成功。正常关闭与重复关闭均需验证。已受理但仅在内存队列中的命令不等于已持久化成功，崩溃恢复由未来具体业务协议处理。

备份首期提供可测试的显式维护操作，不建设复杂自动备份平台。使用 SQLite Online Backup API 或验证可用的 `VACUUM INTO` 等一致性快照方案；根据驱动支持选择。禁止直接复制正在运行的主数据库文件并声称为一致性备份；禁止无依据删除 WAL/SHM。备份使用新目标文件，验证 `integrity_check` 和 `foreign_key_check`；恢复在服务停机且保留原文件的受控流程中验证。定期策略、保留数量及实际恢复运维流程后续确定。WAL checkpoint 按需维护，避免游戏线程阻塞与强制长时间等待读者。

## 8. 构建与 NeoForge 集成

保留 INIT-04 三模块、Java 21、Gradle 9.2.1、ModDevGradle 2.0.150、Minecraft 1.21.1、NeoForge 21.1.268 等已验收基线。SQLite JDBC 仅在持久化及必要的运行时装配/打包配置中出现，不进入核心编译或运行依赖。遵循现有架构检查，必要时仅调整新增合法依赖的规则。驱动、原生库、ServiceLoader/模块名、SLF4J 版本及许可需要验证；不得为了绕过错误而禁用架构检查或覆盖游戏已有日志库。

沿用 `additionalRuntimeClasspath` 与 `jarJar` 技术路线，核实外部 JDBC 依赖和必要传递依赖在开发环境、单一发布 JAR 及嵌套库中均正确处理。检查 Windows 与 CI Linux 的纯 JVM 驱动加载和实际读写，检查最终 JAR 中不含测试依赖、测试数据、个人绝对路径及临时探针。纯 JVM 验证不等于 NeoForge 实际加载，后者由负责人手动执行。

## 9. 实施顺序与验收

建议将 INIT-07 划为三个连续实现工作包，无需重新逐条确认：

1. 连接与事务：驱动、路径、PRAGMA、写线程所有权、读连接、事务端口与作用域、异常处理及真实数据库测试。
2. Schema 与恢复：当前定义初始化、兼容性与损坏区分、失败处理、备份恢复、生命周期及故障测试。
3. NeoForge 集成：服务端组装、驱动打包、开发/发布运行路径、文档、自动化验收及人工启动说明。

测试至少覆盖下表（测试表/夹具不得成为虚构的正式经济业务）：

| ID | 验收项目 |
|---|---|
| T01 | 临时文件数据库创建，PRAGMA 实际值符合规范，重复关闭安全。 |
| T02 | 多 Repository 共享同一事务，成功时共同提交。 |
| T03 | 第二次写入故意失败，第一次写入也回滚；运行时异常同样回滚。 |
| T04 | 嵌套事务、跨线程写入、过期作用域及只读写入均被拒绝。 |
| T05 | 并发读写、快照一致性、读取资源释放；写操作只在权威执行环境执行。 |
| T06 | 外键、唯一约束、BUSY 等异常行为可观测，失败不产生部分资产变更。 |
| T07 | 当前 Schema 首次初始化、兼容重启保留数据、定义和实际结构不符时拒绝启动、损坏或初始化失败时保留文件、初始化失败回滚。 |
| T08 | 关闭重开后已提交数据存在、未提交事务不留下数据。 |
| T09 | 在测试子进程中故意异常退出（未提交/已提交），重新打开验证；不得杀死用户游戏进程。 |
| T10 | 注入提交、回滚或清理故障，验证错误保留、失败隔离及不盲目重试；区分模拟故障与真实进程崩溃。 |
| T11 | 一致性备份、恢复至新路径、完整性及外键检查。 |
| T12 | 启动失败不开放服务、关闭不继续接收写任务；不存在资源泄漏或无限等待。 |
| T13 | 根 clean build、各模块测试、ArchUnit/Gradle 边界、JaCoCo 报告、单 JAR 打包、CI。 |
| T14 | 待 INIT-08 整合验收。负责人手动验证开发服务端启停与重启、独立服务端加载发布 JAR、世界级数据库路径，以及客户端不建立服务端账本。 |

故障注入不能证明硬件断电绝对安全。空模块变为含生产类后，确认对应 ArchUnit 扫描实际执行。项目负责人已取消 INIT-07 单独的人工游戏验收，T14 全部合并到 INIT-08。INIT-07 的纯 JVM 验收记录不代表游戏环境已通过。

## 10. Codex 交付约束

确认 INIT-06 已提交并完成远程 CI，读取根 AGENTS.md、总体设计 V1.1 和现有开发规范。实现范围为 INIT-07。保留其他用户修改，Git Commit 和 Push 需单独授权。ADR 记录连接、事务、当前 Schema 和驱动打包取舍，README 提供人工验收步骤。

禁止自动启动 Minecraft 客户端、独立服务端或 GameTest Server，禁止 Computer Use 操作游戏。自动化以纯 JVM 和 Gradle 构建为主；提交报告须列明实测、跳过、待人工检查项目，提供人工启动命令和日志检查点。若实际驱动/NeoForge 约束要求改变方案，报告原因、替代方案和测试证据，不擅自变更已确认的架构边界。

## 11. 参考链接

- [COCAserver SqliteDatabase](https://github.com/rudin233/COCAserver/blob/09c5eae4c049b2d056efe850671db23285cf8128/folia_plugin/src/main/java/com/flrv/infrastructure/persistence/SqliteDatabase.java)
- [COCAserver TownStockRepository](https://github.com/rudin233/COCAserver/blob/09c5eae4c049b2d056efe850671db23285cf8128/folia_plugin/src/main/java/com/flrv/infrastructure/persistence/town/TownStockRepository.java)
- [COCAserver SettlementService](https://github.com/rudin233/COCAserver/blob/09c5eae4c049b2d056efe850671db23285cf8128/folia_plugin/src/main/java/com/flrv/logic/town/settlement/SettlementService.java#L124-L188)
- [SQLite WAL](https://www.sqlite.org/wal.html)
- [SQLite PRAGMA](https://www.sqlite.org/pragma.html)
- [SQLite Transactions](https://www.sqlite.org/lang_transaction.html)
- [NeoForge 非 Minecraft 依赖](https://docs.neoforged.net/toolchain/docs/dependencies/nonmclibs/)
- [ModDevGradle](https://docs.neoforged.net/toolchain/docs/plugins/mdg/)
