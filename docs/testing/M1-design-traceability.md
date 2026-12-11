# M1 收尾设计追踪矩阵

基线 `b3a141e64ce9d2d30176394b120fbb6f8e5872f9` 加当前工作区。以 M1 总体设计、六份现行专项、公共时间 V1.1、ADR-003/005/006 与持久化规范为准。本文的 ITEM 行采用 [M1.5 V1.1](../design/VE-Item-Integration-Design-v1.1.md)。**符合**表示源码和对应范围的证据吻合，**部分**表示仍有证据缺口，**人工通过**限定于已观察的场景，**人工延期**为负责人接受的未实测项。 [人工证据和延期清单](M1-acceptance.md)

## 总体与共同边界

| 设计编号 | 实现位置 | 测试证据与核查方式 | 结论 |
|---|---|---|---|
| M1-D01 | `actor/accounting/goods/inventory/item/settlement` 六包，实施进度 | 工作包下的生产源和包扫描 | 符合 |
| M1-D02 | 六域服务，`M1Commands.Application` 负责装配 | `ModuleArchitectureTest.productionM1DomainsMaintainDependencyDirection` | 符合 |
| M1-D03 | 实施进度，先 Settlement 后 Item | 上轮阶段结果，当前回归 | 符合 |
| M1-D04 | Accounting 与 Inventory 无相互依赖 | 真实生产字节码 ArchUnit | 符合 |
| M1-D05 | `Settlement` 只有指定交易双方 | 结算成功、拒绝和关闭测试；代码无市场模块 | 符合 |
| M1-D06 | `ItemTransfers`、`SqliteItemTransfers`、`PlayerItemCommands` | V1.1 真实 SQLite 协议与文件验证；真实世界只在明确验收配置启动转换 | 正常入库人工通过，出库人工延期 |
| M1-D07 | `m1_account`、`m1_stock` 各自权威，`Settlement` 协调 | 双边精确余额/头寸、预留及对账断言 | 符合 |
| M1-D08 | `M1SettlementTest` 验证纯经济闭环 | 真实 SQLite、故障、混合属性序列 | 内部自动化通过；完整游戏闭环尚未验证，人工延期 |
| 请求身份与重放（Actor §11、Settlement §5–7） | `EconomicRequest.apply` 按执行者/操作/请求 UUID 及条款散列区分；`Execution.once` 与效果同事务 | 同键变更数量拒绝、同键/新键重试不再成交；结算崩溃恢复 | 部分。重要业务操作有执行时点与业务流水，但通用请求行只保存散列和结果，没有统一的请求→审计流水/执行时点索引。 |
| 账本写入、连接与边界（PERSIST-01～04、06～09） | `SqliteConnections`、`SqliteTransactions`、`SqliteUnitOfWork`、`EconomicRuntime` | 真 SQLite、事务作用域、线程/嵌套拒绝、生产依赖测试 | 写边界符合。PERSIST-03 的独立有界只读能力已存在；当前 `balance/stock/offers` 仍走统一命令的写事务并取得序号，读路径为部分实现。 |
| 同事务重验（PERSIST-05） | `Settlement.accept`、`ActorService.authorize`、`Accounting/Inventory` | 原卖方代理撤销、错误身份、余额不足、C/T/B 顺序 | 符合 |
| Schema/生命周期（PERSIST-10、13） | `SqliteSchema`、`SqliteEconomicTimeStore`、`ServerDatabaseLifecycle` | 旧版本保持文件、拒绝写入，测试不重建玩家账本 | 自动化符合；时钟和账本同世界正常重启人工通过 |
| 提交结果与失败隔离（PERSIST-11、12） | `SqliteTransactions.run/quarantine`、`SqliteDatabase.dispatchEconomicPump` | 真实结算提交故障双情形：调用均不返回成功，后续不写，隔离标记存在，重开被拒；离线读取验证提交事实 | SQLite 路径符合；没有证明实体资源同样安全 |
| 备份、故障与部署（PERSIST-14～16） | `SqliteSnapshots`、发布 JAR、临时 SQLite 与子进程测试 | 现有数据库备份回归，验收夹具导出一致快照，JAR 三嵌套项检查 | SQLite 范围符合；实体协调备份待验；实测 JAR 已在独立服务端加载 |

## 六个专项

| 规则 | 实现位置 | 测试证据与核查方式 | 结论 |
|---|---|---|---|
| A-01 | `M1Commands.open` 使用在线来源，`ActorService.personal/ensure`、`m1_actor UNIQUE(kind,source)` | `M1LedgerTest.actorIdentityAuthorityRevocationAndRestartUseAuthoritativeTransactions`；经原版命令源码核对来源与上下文区别 | 单玩家真实认证和主体创建人工通过，EA-T12 其余场景延期 |
| A-02 | `ActorService.register/requireUse`，无公开非个人登记入口 | 四类登记、错误 SystemUse 拒绝，检查命令注册 | 符合 |
| A-03 | `ActorService.grant/revoke/authorize`、活跃授权唯一索引 | 具体权限、代理撤销、依赖扫描；存储不转移资产 | 符合，正式企业治理不在本期 |
| A-04 | `ActorService.restrict/authorize`，不提供终止入口 | SQLite 限制后新交易权限拒绝，原业务取消权限保留，重开保留状态 | 部分。恢复与终止记录分支源码存在，未覆盖全部状态组合。 |
| A-05 | `M1Commands.add` 验证真实来源、`ActorService.authorize`、`Settlement.accept` | 修复上下文实体可替代实际指令来源的问题；事务内撤销反向测试 | 单玩家真实认证人工通过，双玩家权限隔离和拒绝场景延期 |
| ACC-01 | `Money.parse`、`m1_account` INTEGER | 两小数位、过小/溢出拒绝；整数断言 | 符合 |
| ACC-02 | `Accounting.open`、`m1_account.actor UNIQUE` | SQLite 个人开立、重放和零资产，Actor 注册不调用账户服务 | 个人零余额开户人工通过；四类账户重启组合未完整逐项测试 |
| ACC-03 | `Account` 和 SQL CHECK；`Accounting.move` | 买方资金不足保持 OPEN，没有扣款；余额/预留核对 | 符合 |
| ACC-04 | `reserveTrade/consumeTrade/releaseTrade`、`m1_fund_hold` | 部分消费/释放、交易整笔过账和七类资产/完成路径故障 | 符合核心生命周期。当前资金用途固定为交易；没有通用预留。 |
| ACC-05 | `SqliteAccounting.change/reconciled` | 流水写点失败回滚、SQLite 余额与流水/预留对账 | 部分。能对账；内部流水没有完整结构化执行者与操作收据关联。 |
| ACC-06 | `Accounting.move/bootstrap/retirePublicFunds`、供给单例 | 资金守恒属性、引导回归、源码审查回收路径 | 部分。仅一次引导提供正式发行，回收缺少独立随机回归；无后续货币发行政策或公开入口。 |
| ACC-07 | `M1Commands.bootstrap` 三个启动配置、`Accounting.bootstrap` | 默认关闭、同键改变金额没有再次发行、公开命令无发币 | 符合；资金测试分配工具在测试源集中 |
| ACC-08 | `Accounting.transfer` 限 PERSONAL 与授权、检查目标 ACTIVE | 个人转账与混合守恒；企业拒绝可由代码的主体类型分支核对 | 符合源码设计；不开放企业任意提现 |
| GOODS-01 | `goods/m1-catalog.txt`、`GoodsCatalog.load` | 四项清单，未知原版物品拒绝 | 符合 |
| GOODS-02 | `Good` 命名空间校验、持久 ID | 定义与 SQLite 重开核对 | 符合 |
| GOODS-03 | `Good.semanticKey` 声明 ITEM/1，库存用 long | 头寸及数量测试，实测标准铁锭栈和入库数量 | 经济数量自动化符合，标准铁锭入库人工通过 |
| GOODS-04 | `GoodsCatalog` 的 ID/物品唯一映射 | 代码拒绝重复键并按 ID 排序；重启指纹校验 | 符合定义层 |
| GOODS-05 | `GoodsCatalog`、`M1Commands.initialize`、`PlayerItemCommands` 校验锁定默认堆叠和实际槽位 | 替身拒绝非标准补丁和未知商品、NeoForge 编译、文件组件比对 | 标准铁锭实际转换人工通过，非标准及特殊组件拒绝人工延期 |
| GOODS-06 | `SqliteGoods.initialize`、启动时冻结目录 | 重启同定义成功，变更定义拒绝；源码无 reload 路径 | 启动不兼容时关闭 M1 写入，实际 reload 人工延期。当前服务端没有注册领域到期处理器；未来接入前须验证目录及各领域前置状态先于相关任务恢复 |
| GOODS-07 | `Good` 具备显示分类与独立标志 | 标志读取、对账指纹；市场价格无依赖 | 符合 |
| INV-01 | `Inventory.Key`、`m1_stock` 三列主键/FK | 真 SQLite 三元组、拒绝跨主体查询 | 账本自动化符合，真实玩家本人库存查询通过 |
| INV-02 | `Inventory.initialize/depot`、`m1_depot` 固定 code、`PlayerItemCommands.eligible` | 受信公共保管人、固定仓 ID | 逻辑仓自动化符合，固定入口正常入库人工通过 |
| INV-03 | `transferTrade` 的目标继承源位置/商品 | 交割保留仓、双方数量精确、保管不授予权限 | 符合 |
| INV-04 | `Position`、`m1_stock` CHECK、`claimDeposit`、容量查询与精确加法 | Long 上限和在途 claim 测试；纯经济守恒 | 符合当前已开放路径 |
| INV-05 | `Hold`/用途枚举、`requireHold`、`reserve/release`、流水 | 错误用途拒绝、部分消耗和释放、故障及终态归零 | 核心符合；流水没有统一记录显式执行者 |
| INV-06 | `transferTrade`、`finalizeDeposit/finalizeWithdrawal` | 经济守恒、实用型协议的重复提交、明确未交付的回退 | 账本自动化符合，入库守恒与重启持久化人工通过，出库延期 |
| INV-07 | `M1Commands.register`、Inventory 仅受控服务调用、ArchUnit | 命令清单和发布包核对 | 符合当前入口限制 |
| SET-01 | `offer`、`Money`、`m1_trade_offer` 约束 | 指定买方、不同业务参与者、正数、余额不足的反向测试；仓由服务端取 | 符合 |
| SET-02 | `Settlement.offer/accept`、服务端只暴露指定提议 | 建单只预留商品、买方显式接受 | 符合 |
| SET-03 | `Settlement.close/release`、`SqliteSettlement.transition` | 取消先于接受、买方拒绝重放、持仓预留核对 | 符合 |
| SET-04 | `Settlement.accept` 事务内校验卖方原授权、买方、库存和账户 | 原授权撤销后拒绝、余额不足保持 OPEN、错误身份拒绝 | 符合所测范围 |
| SET-05 | 一次经济命令事务内写四账面、提议状态、结算和 `recordIntent` | 资产/审计/预留/状态/幂等/事件写点注入，SQLite 子进程两场景 | 自动化通过；结算记录引用提议，流水按同事务序号关联，尚无显式流水引用。已验证事件意图持久化，外部投递消费者待后续 |
| SET-06 | `authorize` 限制安全收尾，`Settlement.invalidate` 不做资产没收 | 原代理撤销保留预留，受信收尾释放 | 符合；受信收尾落为 `INVALIDATED`，当前没有普通玩家命令或定时调用入口 |
| SET-07 | `EconomicRequest.apply`、`m1_settlement.offer UNIQUE`、提交后回执 | 同键异内容、同键及新键重放、真实未知提交不确认、子进程崩溃 | 符合 SQLite 路径 |
| ITEM-01 | `ItemTransfers.requirePersonal`、`PlayerItemCommands.eligible` | 错误主体、限制状态；固定入口和在线会话 | 事务授权自动化符合，单玩家在固定入口人工通过 |
| ITEM-02 | `ItemTransfers.practicalPlan`、`PlayerItemCommands.apply` | 拒绝未知商品、组件、数量不足、非空槽和堆叠上限；NBT 测试检验组件差异 | 标准铁锭实际背包槽 0 入库通过；其余槽位、组件和出库人工延期 |
| ITEM-03 | `m1_player_conversion`、`beginPractical`、`PracticalItemConversion.convert` | 先提交再派发、同键重放、同键异条款、同玩家并发、SQLite 重开 | 自动化通过，入库跨重启同键返回同一操作且资产不变 |
| ITEM-04 | `server.playerDataStorage.save`、`PlayerItemSnapshot.matches` | 当前 NBT 的标记、槽、版本、损坏及旧备份反向用例 | 正式 NBT 判定自动化通过；正常入库调用保存和跨重启实体数量人工通过 |
| ITEM-05 | `ItemTransfers.finishPractical`、`SqliteItemTransfers.pending/inspect` | SQLite 写失败、出库发放或保存结果未知、明确未变更回退、重启无重做 | 符合 V1.1 已测范围，异常处理由管理员确认 |
| ITEM-06 | `ItemTransfers` 调用 Inventory，事务内消费 claim 或处理扣减 | 真实 SQLite 数量、出库前的扣减和 ArchUnit | 账本自动化符合，入库人工通过，出库人工延期 |
| ITEM-07 | `PlayerItemCommands.acceptanceEntry` | 缺省关闭，显式 JVM 参数、专用世界名、独立在线服务端和坐标；人工记录见联合验收 | 隔离启用人工通过；移除参数后禁用为静态验证，人工延期 |

## 公共时间 V1.1

| 规则 | 实现位置 | 测试证据与核查方式 | 结论 |
|---|---|---|---|
| TIME-01 | `EconomicRuntime.sample/takeSample`、`System.nanoTime` | 等效驱动和分段采样；无 Minecraft tick 写时钟 | 自动化符合；ET-15 人工通过 |
| TIME-02 | `EconomicRuntime.Options.REALTIME` 与 `EconomicCalendar.DEFAULT` | 1,200 经济刻和正常倍速 | 符合 |
| TIME-03 | `EconomicScheduler.step/command` 及 `EconomicSchedule` | 事件和无事件跳跃、混合轮转 | 符合 |
| TIME-04 | 时钟启动和关闭逻辑，与生产/收获无绑定 | 暂停、恢复、重启测试 | 核心符合；无玩家、一般 TPS 变化与正常启停人工通过，作物自然生长属 M3.1 |
| TIME-05 | `EconomicRuntime` 有界入口与 `EconomicScheduler.command/step`，SQLite 全局 sequence | B 阻塞普通命令，真实崩溃、提交异常；M1 多写点共享序号 | 符合 |
| TIME-06 | 注入式单调源、手动、实时和加速复用调度 | 多模式结果一致，Gradle/ArchUnit | 符合 |
| TIME-07 | `EconomicCalendar.VERSION=2`、`season`、`SqliteEconomicTimeStore.initialize` | 月季年及四季边界、自定义日长、溢出；真实旧账本的 C/T/B、计划与元数据保持 | 符合 |
| TIME-08 | 时间类型与领域决策分开 | 代码未新增经济周期系数或结算绑定 | 基础设施符合，无后续业务周期实测 |
| TIME-09 | `EconomicSchedule` 的锚点/间隔和一次性到期；`EconomicInterval` 半开窗口 | 锚定、顺序、边界、跳跃测试 | 调度符合；业务滑动统计视图未实现 |
| TIME-10 | `EconomicRuntime.Phase`、SQLite quarantine | 暂停/保护不补偿预算，未知提交拦截；运行阈值无实测 | 自动化符合，严重过载、长时间压力及生产阈值未实测 |
| TIME-11 | 当前账本 `ve_time_clock` 单例，同一 SQLite writer | 相同路径回归和按模块依赖扫描 | 符合 |
| ET-15 | 专用服务端生命周期、`/ve_time_status` | 负责人日志和确认，空服、昼夜、10/20/40 TPS、正常关服和同世界重启 | 人工通过，停机不补算 |

## 测试质量审查及保留项

- **EA-T01～T12**。已有单个真库测试覆盖排队去重、撤销、限制、重开，但不能替代角色/状态随机序列、TERMINATED 夹具、所有审计写点的故障矩阵。EA-T12 已覆盖真实在线认证及个人开户，双玩家隔离和拒绝仍延期。
- **ACC-T01～T09、INV-T01～T07**。旧属性测试同组样本只接受或只撤销，且只核对末端资产总量。现混合接受、取消、拒绝和个人转账，在每步检查两边余额/头寸、预留和对账。资金发行/回收与库存跨资源增减的全组合仍未覆盖。
- **GOODS-T01～T06**。测试加载器用可控谓词，证明目录规则而非实际 NeoForge Registry 组件覆盖。目录相同/不相同时的重启是实际 SQLite。
- **SET-T01～T08**。旧注入能证明七处抛错后的基本状态，但没有覆盖资金/库存流水、预留结清、终态与幂等写入。现纳入这些写点并检查无残余资金预留、流水、结算行和意图。子进程 `halt` 证明进程退出边界，不能模拟 JDBC 返回未知结果；另加两种真实 JDBC COMMIT 故障注入。外部事件消费没有实测。
- **M1.5**。V1.0 的 ITEM-T01～T11 和 D01～D12 保留历史范围。现使用 `PracticalItemConversionTest` 运行真实 SQLite 协议并以背包替身验证数量和派发次数。用 `PlayerItemSnapshotTest` 检查生产代码的文件判断。负责人另已在实际在线会话验证正常铁锭入库和正常重启，人工出库及拒绝路径延期。 [现行人工验收](M1-acceptance.md) · [历史研究](M1.5-storage-research.md)
- **ET-01～ET-14** 现有证明不变。本轮未改时间规则。健康停机、空服、昼夜和一般 TPS 变化在 **ET-15** 已人工通过；生产阈值无实测。 [INIT-09 V1.1 验收](INIT-09-calendar-v1.1.md)
