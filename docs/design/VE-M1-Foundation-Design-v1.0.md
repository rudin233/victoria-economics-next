# Victoria Economics Next — M1 经济基础与资产管理总体设计规范 V1.1（公共时间兼容性修订，归档路径不变）

- 日期：2026-12-10
- 状态：M1-D01～D08 已确认。六个专项的现行版本列于 §11，阶段证据见收尾报告。
- 归档路径：`docs/design/VE-M1-Foundation-Design-v1.0.md`
- 原设计基线：`rudin233/victoria-economics-next` / `main` / `9981683511dd226a1228078a1a99f6409cbac96d`
- 2026-12-10 公共时间修订核查基线：`b3a141e64ce9d2d30176394b120fbb6f8e5872f9`；M1-D01～D08 和各专项业务规则保持不变。
- 范围：工作包划分、领域边界、依赖、实施顺序、公共约束、验收。本文不是代码实施报告。

## 1. 设计依据及优先级

以新版仓库的 [AGENTS.md](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/AGENTS.md)、[总体设计 V1.1](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/docs/design/VE-Server-Design-v1.1.md)（EA-01～17、INF-01～12、ARCH-01～31）、[架构概览](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/docs/architecture/architecture-overview.md)、[持久化 V1.0](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/docs/architecture/VE-Persistence-Design-v1.0.md)（PERSIST-01～16）、[编码规范](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/docs/development/coding-conventions.md)及[测试策略](https://github.com/rudin233/victoria-economics-next/blob/9981683511dd226a1228078a1a99f6409cbac96d/docs/testing/testing-strategy.md)为依据。

GitHub 正式公共规范 [经济时间 V1.1](https://github.com/rudin233/victoria-economics-next/blob/b3a141e64ce9d2d30176394b120fbb6f8e5872f9/docs/architecture/VE-Economic-Time-Design-v1.0.md)（归档路径 `VE-Economic-Time-Design-v1.0.md` 不变）与项目来源 V1.1 正文一致。TIME-01～11 已确认，TIME-04/07 以最新修订为准；逻辑时点、顺序、事务和恢复协议不得由领域替换。INIT-08 最低人工验收已通过。INIT-09 已实施 V1.1 日历修订并通过 ET-15 人工验收。 [时间验收](../testing/INIT-09-calendar-v1.1.md)

负责人最新明确决定：VE 自研货币账本，不依赖 Economy Core。最新总体设计 V1.1 与 INIT-08 已明确不引入 Economy Core。旧版 VE、COCAserver 只作参考，不能自动继承其业务规则。遇到矛盾应报告，不擅自融合。

## 2. 目标与非目标

M1 提供主体身份及授权、货币账户、商品定义、经济库存、同资源结算及物品跨资源转换，最终形成最小商品交易闭环。先验证纯经济闭环，再验证真实物品入库—交易—出库的游戏闭环。

不实现完整企业治理、银行、外汇、金融资产、房产、工资、人口消费、工业生产、订单簿、撮合、物流网络、品牌质量或网页市场。后续领域复用 M1 的公开能力，同时保有各自业务状态的权威性。不建立通用 Asset 聚合、通用 Reservation 聚合、通用 Saga 框架或预建空业务包。

## 3. 已确认决策索引

| ID | 决策 | 确认方案 |
|---|---|---|
| M1-D01 | 工作包 | 保留原六个工作包及编号，不新增或拆分。 |
| M1-D02 | 业务性质 | Actor、Accounting、Goods、Inventory 为基础业务模块；Settlement、Item Integration 为协调模块，不强制六个独立限界上下文。 |
| M1-D03 | 开发顺序 | M1.1 → M1.2 → M1.3 → M1.4 → M1.6 → M1.5。 |
| M1-D04 | 资金与库存 | Accounting 与 Inventory 无直接相互依赖，由上层业务协调。 |
| M1-D05 | 结算与市场 | Settlement 不实现订单簿、撮合与价格形成。 |
| M1-D06 | 物品集成 | 跨资源业务状态与协调逻辑在 core；世界操作在 neoforge；持久化在 persistence。 |
| M1-D07 | 资产权威 | 不建立统一管理所有资产的聚合，各资产领域独立维护权威状态。 |
| M1-D08 | 闭环验收 | 先纯经济闭环，后实体物品与经济系统联合闭环。 |

以上八项由负责人在本轮明确全部同意。专项业务规则由本轮负责人整体授权采用，以六份专项规范为准；候选类名、接口及表结构仍为可调整工程细节。

## 4. 工作包及状态权威

| 编号 | 模块 | 职责与权威 | 不负责 |
|---|---|---|---|
| M1.1 | Economic Actor | 主体 ID、类型、身份绑定、存续状态、最小有效代理授权及校验 | 资产余额、库存、企业股权与治理、人口模型 |
| M1.2 | Accounting | 单一数字货币账户、余额、预留、转移、货币账本、合法发行回收的记账能力 | 发行政策、完整财务会计、银行及外汇、商品库存 |
| M1.3 | Goods | 商品经济定义、稳定标识、单位及标准化交易资格、经济属性目录 | 存量、市场价格、需求与品牌模型；不替代 Minecraft Registry |
| M1.4 | Inventory | 经济库存、数量、所有权、位置、保管、可用及预留、受控变更 | 实体槽位、物流路径和费率、货币及市场订单 |
| M1.5 | Item Integration | 受控出入库协调、跨资源操作身份、状态、恢复；游戏物品映射适配 | 任意自动化接口、独立的重复商品账本、生产规则 |
| M1.6 | Settlement | 合法交易指令校验、资金与商品的原子交换、结算结果及幂等记录 | 订单簿、撮合、市场定价、运输及复杂清算 |

Goods 是定义目录，首期可采用不可变定义对象，无须为形式引入聚合。Settlement 首期可采用应用服务及必要结算记录，不必建设完整独立限界上下文。Item Integration 不只是技术适配，必须拥有转换操作的可恢复业务状态，但不另建货币或商品余额权威。

Actor 身份与资产所有权、实际执行者与经济承担主体、企业股权与经营授权分别建模。Enterprise 后续负责企业组织和授权产生的业务依据，不能另外维护一份与 Actor 相冲突的有效操作权限状态；具体 M1 权限接口按 Actor 专项确定；Enterprise 业务依据留待后续。虚拟人口可以聚合为主体，不要求逐人开户或逐人建主体。玩家离线不终止主体。

## 5. 依赖关系

箭头 A → B 表示 A 使用 B 的公开业务能力，不允许直接修改 B 的内部状态，也不代表运行时调用顺序。

```mermaid
flowchart TD
    S[Settlement] --> A[Accounting]
    S --> I[Inventory]
    S --> E[Economic Actor]
    S --> G[Goods]
    X[Item Integration] --> I
    X --> E
    X --> G
    A --> E
    I --> E
    I --> G
```

| 模块 | 允许直接依赖的 M1 业务能力 |
|---|---|
| Economic Actor | 无 |
| Goods | 无 |
| Accounting | Economic Actor |
| Inventory | Economic Actor、Goods |
| Settlement | Actor、Accounting、Inventory、必要 Goods 查询 |
| Item Integration | Actor、Goods、Inventory |

Actor 不持有账户或库存聚合；Accounting 与 Inventory 不互相依赖；Goods 不依赖库存；Settlement 不依赖 Market 或 Minecraft；Inventory 不依赖 ItemStack。业务依赖通过稳定 ID、不可变 DTO、公开接口及必要事件实现。跨领域事务内调用参与既有事务作用域的能力，不调用另一个会重新开启事务的顶层用例。

## 6. 三模块映射与候选领域模型

保持现有 `ve-core`、`ve-persistence`、`ve-neoforge` 三 Gradle 模块，不新增 Gradle 工程。根包 `com.bbmurloc.victoriaeconomics`。

- core：按需形成 `actor`、`accounting`、`goods`、`inventory`、`settlement`、`itemintegration`；放领域模型、应用编排及技术无关端口。
- persistence：按实际需要组织 `persistence.actor`、`persistence.accounting`、`persistence.inventory`、`persistence.settlement`、`persistence.itemintegration` 等适配；复用 `persistence.sqlite` 及当前 schema 清单。
- neoforge：运行装配、命令、身份解析、Registry/ItemStack 和实际库存适配（可采用 `integration.item`）。

| 工作包 | 候选类型（非冻结 API） |
|---|---|
| Actor | EconomicActor、EconomicActorId、ActorType、ActorStatus、ExecutorId、AuthorityGrant、ExecutionContext |
| Accounting | Account、AccountId、Money、FundReservation、LedgerTransaction、LedgerEntry |
| Goods | GoodDefinition、GoodId、GoodCategory、GoodCatalog |
| Inventory | Inventory、StockEntry、StockLocationId、GoodsQuantity、GoodsReservation |
| Settlement | SettlementService、SettlementId、SettlementRecord 或等效最小记录 |
| Item Integration | ItemTransferOperation、操作 ID、转换状态、世界库存端口 |

聚合边界按不变量决定，不按表数划分；上述名称属于候选。Inventory 聚合粒度、Goods 加载、账户数量、预留生命周期、账本、授权与转换协议均已在本包对应专项确定。

## 7. 事务与公共执行约束

### 7.1 同资源业务

沿用 PERSIST-01～16：每服务端存档同一 SQLite 账本，主世界与殖民地共享。采用 WAL/FULL、外键、单写多读、统一事务、轻量 Unit of Work。所有资产变更走单一权威经济执行环境，读取并在写事务内重验业务条件。Repository 不独立提交，不泄露 Connection，不嵌套事务；事务不等待 Minecraft 或外部网络。

T1：主体、货币转账、预留、库存变更等本领域事务。T2：商品结算，以及将来涉及多个领域的主体开设等业务，使用同一 SQLite 事务。T3：实体出入库等跨资源操作，依靠经专项批准的持久化协调与恢复协议。T4 长期运输、合同等不属于本期实施范围。

普通商品交换须具有合法的买卖双方业务授权或已成立的合法交易依据，不能因任一执行者有操作权就任意从另一方扣款/扣货。写事务内检查身份、权限、预留归属和资产条件；资金转移、商品交割、结算结果、幂等记录及必要 Outbox 共同提交。成功后再发布；明确回滚则无部分变更；提交结果未知则隔离、核实持久化操作记录，禁止盲目重试。相同操作键不得造成重复扣款或交割；不同请求内容复用同一键应明确拒绝。审计与必要 Outbox 不等于提前实现通用事件总线。

### 7.2 资产不变量

- 货币使用明确精度的定点整数，禁止浮点作为权威金额，拒绝溢出及未授权负余额；普通转移不增加或减少货币总量。合法发行与回收独立授权和记账，M1 仅批准明确受控的零初值及单次公共资金引导；长期发行政策不属于 M1。
- 资金及商品均区分总量、可用量、预留量；普通可用资产操作不可绕过预留，预留不可重复消费或释放造成超额可用。
- 商品所有权与位置、保管关系分离；所有权转移不必然移动商品，位置变更不必然转移所有权。位置变更权限及方式需专项确定，不得据此允许任意远程搬运。
- 普通商品转移保持数量守恒；生产、消费、合法入库出库等来源/去向需要明确合法依据。M1 商品使用整数单位，不支持小数。
- Minecraft Registry 是注册物品的权威；VE Goods 是经济定义权威；Minecraft 保存实体物品，Inventory 保存经济库存。同一物资不可同时作为可取出实体库存和可出售经济库存。
- 企业与个人资产严格分离；代理权限不意味着个人取得企业资产所有权，也不等于具备任意自我交易、分红或资产抽取权。

### 7.3 跨资源物品转换

SQLite 事务不能覆盖 Minecraft 的独立存档。先扣物再加库存与先加库存再扣物都不能单独保证崩溃安全。M1.5 必须单独设计受控入口、明确的物品等价规则、持久操作状态、单玩家单在途限制、原版保存证据、幂等及人工核实路径。若不能证明安全，限制或禁用相应转换。首期建议先覆盖有限入口及标准化物品；不默认开放任意箱子、管道、Create 机器或附魔/耐久等特殊物品。现行首期协议及接受的跨资源故障边界见 [M1.5 V1.1](VE-Item-Integration-Design-v1.1.md) 与 [ADR-006](../decisions/0006-practical-item-conversion.md)。

## 8. 公共经济时间约束

遵守 `VE-Economic-Time-Design-v1.0.md` 的 V1.1 正文及 ADR-005，不建立 M1 专用时钟。

- 经济时间独立于 Minecraft Tick、昼夜和真实 UTC；1 倍速每有效秒 1 经济刻，初始 1,200 刻为一经济日；日历按 7/15/45/180 日定义周/月/季度/年，四季各 45 日；默认月 18,000 刻、季度及季节 54,000 刻、年 216,000 刻。所有单位与边界调用公共 EconomicCalendar，不在 M1 重复定义。停机不产生新经济时间，玩家离线及区块卸载不普遍冻结经济。
- TIME-04 允许经专项批准的自然过程按稳定 C 惰性补算，目前批准作物自然生长；不补人工或未实际运行的机械产量，不自动收获、入库或创造商品。农业具体实现归 M3.1，M1 不增加自然过程处理器。暂停、过载保护、停机及恢复仍遵守统一时间协议。
- 即时业务不需要等待新经济刻，但必须通过统一有界受理入口，在稳定 `committedTick` (C) 执行；存在未闭合 `activeBoundary` (B) 时不得插入普通经济修改。时间推进及普通命令遵循同一权威排序。
- `executedAt` 取权威执行时点（即时 C、到期工作 B），`executionSequence` 随业务事务提交。同一原子操作共享全局序号，可附局部序号。真实 UTC/MC Tick 仅作独立审计字段，不替代经济生效时点。
- 请求到达时间、用户提供时间、队列位置均不得作为权威生效时间；经济时刻不能单独充当操作幂等键。周期任务采用公共 `EconomicPeriodId` 等稳定身份，领域不能自行产生独立时间轴。
- 未来若给预留引入自动过期，应采用公共一次性到期调度及相应屏障，M1 预留与交易提议不设自动过期；由合法业务取消或恢复释放。
- 跨资源确认在合法权威入口处理，不回填过去时点；不能在数据库事务内同步等待世界线程。

**实施状态**。INIT-09 日历修订先于 M1 实施。持久化日历定义版本为 2，旧版账本明确拒绝并原样保留；ET-01/12 回归及 ET-15 人工验收已通过。后续领域复用同一权威经济入口与单写线程。

## 9. 开发顺序与阶段门槛

| 顺序 | 工作包 | 完成标准 |
|---|---|---|
| 前置（不属于 M1） | INIT-09 V1.1 日历修订 | 更新公共日历与持久版本、拒绝旧版账本、自动化回归；农业补算留待 M3.1。 |
| 1 | M1.1 Actor | 身份、主体唯一性、状态、最小授权及资产隔离前置能力；纯 JVM + 真实 SQLite 测试。 |
| 2 | M1.2 Accounting | 账户、受控资金操作、预留和账本；金额、守恒、幂等、重启及回滚测试。 |
| 3 | M1.3 Goods | 合法定义与稳定标识、目录查询、单位与交易资格；映射规则见 Goods 与 Item Integration。 |
| 4 | M1.4 Inventory | 数量、归属、位置、预留及受控变更；守恒、隔离、重复操作与重启测试。 |
| 5 | M1.6 Settlement | 纯经济闭环；资金与商品同事务、失败回滚、未知提交与重复请求处理。 |
| 6 | M1.5 Item Integration | V1.1 有限入口、持久幂等、未知结果保留及人工核实，适用 ADR-006。 |
| 7 | M1 联合验收 | 内部原子交易已自动化验收，实际入库和正常重启重放已通过。完整游戏闭环获准延期。 |

六份专项设计已按负责人整体授权直接形成基线；使用分阶段 Codex 提示词逐包实施、自动化验收及必要人工验收。无需再逐条确认已载明规则。Accounting 与 Goods 理论上可独立推进，但本轮采用上述已确认顺序。每阶段的测试夹具不是正式资金发行、主体创建或商品供给机制。INIT-09 日历修订自动化验收完成前，不进入 M1 正式代码实施；未具备安全能力，不允许将未验收功能开放给玩家。

## 10. 测试与交付规范

JUnit/AssertJ：正常、边界、拒绝及不变量；jqwik：随机合法操作下的守恒、授权隔离及预留约束；ArchUnit：三模块和业务依赖方向；真实临时 SQLite：事务、外键、重启、故障注入、重复请求。需要时以子进程异常退出验证真实崩溃边界；不能只模拟普通异常。Item Integration 按 V1.1 验证跨资源执行顺序、未知结果、残余容量及幂等，游戏证据限于实际测试场景。

Schema 遵循开发期当前结构规范：新增业务表按受控资源清单初始化，兼容库继续使用；不兼容则停止启动、保留原文件，不自动清库、不维护历史迁移。修改架构时按授权更新 ADR；专项业务规则经批准后归档，文档、代码与验收状态严格区分。

运行适用 Gradle 构建、单元/属性/集成/架构测试、JaCoCo 和 Git diff 检查；游戏客户端、独立服务端、GameTest Server 由负责人手动启动，开发代理不得自动启动或通过 Computer Use 操作游戏。Commit、Push 及远端修改需单独授权。报告明确实际执行、跳过、失败、风险、人工验收和 Git 状态。

## 11. 专项索引与本次交付状态

本轮将六个工作包的首期业务决策一次性完成设计，按负责人“全部直接生成、全部采纳”的整体授权形成实施基线。仍不扩大到 M2 以后领域，也不把技术假设当作已验证实现。

| 实施顺序 | 专项文件 |
|---|---|
| 1 | [VE-Economic-Actor-Design-v1.0.md](VE-Economic-Actor-Design-v1.0.md) |
| 2 | [VE-Accounting-Design-v1.0.md](VE-Accounting-Design-v1.0.md) |
| 3 | [VE-Goods-Design-v1.0.md](VE-Goods-Design-v1.0.md) |
| 4 | [VE-Inventory-Design-v1.0.md](VE-Inventory-Design-v1.0.md) |
| 5 | [VE-Settlement-Design-v1.0.md](VE-Settlement-Design-v1.0.md) |
| 6 | [VE-Item-Integration-Design-v1.1.md](VE-Item-Integration-Design-v1.1.md) |

公共时钟 V1.1 保留正式路径 [VE-Economic-Time-Design-v1.0.md](../architecture/VE-Economic-Time-Design-v1.0.md)。[Item Integration V1.0](VE-Item-Integration-Design-v1.0.md) 与 [NO-GO 技术试验](../testing/M1.5-feasibility-spike.md) 作为历史归档。

M1 的实施、已验收范围、延期项和工程欠项见 [收尾报告](../testing/M1-closeout.md)。实体转换默认关闭，常规运营启用须另行批准。
