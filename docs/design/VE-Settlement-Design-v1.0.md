# Victoria Economics Next — M1.6 Settlement 专项设计 V1.0

- 状态：现行 V1.0。SQLite 原子结算、守恒和重放已通过核心回归，双玩家游戏成交与联合闭环延期。 [设计追踪矩阵](../testing/M1-design-traceability.md)
- 实施顺序：M1.4 后、M1.5 前。基线：main `9981683511dd226a1228078a1a99f6409cbac96d`。
- 依据：EA/INF、M1-D03～05/08、Actor、Accounting、Goods、Inventory、PERSIST、TIME。

## 1. 首期范围和业务决策

Settlement 协调已经授权的商品与货币交换。为避免任何一方单方面扣另一方资产，M1 引入最小双边交易提议（direct trade offer），不是订单簿或撮合引擎。以后 Market 可以用已成立 Fill/合法订单授权调用同一结算能力，但不能直接复用任意未经授权的内部扣款接口。

| ID | 首期采用 |
|---|---|
| SET-01 | 一笔交易仅含一个买方、一个卖方、一种商品、一处共同仓、正整数数量及正的固定总价；双方不同 Actor、账户已开设且 ACTIVE。 |
| SET-02 | 卖方经授权向指定买方提出不可变交易提议并预留商品，买方经授权主动接受；不支持公开订单簿、自动匹配、议价、部分成交、手续费、税费、运费。 |
| SET-03 | 提议在 OPEN 状态时可由卖方当前合法代理撤销，或买方拒绝；无需自动过期。撤销/拒绝原子释放商品，已成交不得撤销。 |
| SET-04 | 接受时重验双方主体、原卖方执行者当前针对卖方的 TRADE_OFFER 权限、买方 TRADE_ACCEPT 权限、提议及预留归属、商品及仓、价格及账户余额；交易条件变更拒绝，不隐式改价。 |
| SET-05 | 买方接受时在同一外层事务内预留并立即使用货款、向卖方转账、交割卖方预留商品、记录提议终态和结算结果，任何必要步骤失败整体回滚。 |
| SET-06 | 权限撤销或主体限制不自动没收预留；无继续成交资格的提议可由原主体当前合法取消方或受信恢复任务按具体依据关闭并释放。受限主体只开放该窄收尾，不开放新交易。 |
| SET-07 | 结算成功以数据库已知提交为准；一提议最多一条成功结算；重复请求幂等，同键异内容拒绝。 |

总价是双方约定的货币最小单位，不引入隐含市场价格；单位参考价展示可派生（明确舍入），不参与结算。交易数量不因买方资金不足自动缩减。买方拒绝、卖方撤销、成交三种竞争由权威顺序与当前状态裁决。

## 2. 状态及模型

`TradeOffer` 小聚合：OfferId、sellerActorId、buyerActorId、sellerExecutorId（来源授权审计）、sellerAccountId、buyerAccountId、locationId、goodId、quantity、totalPriceMinor、goodsReservationId、status、createdAt/sequence、terminal metadata。条款创建后不修改；修改即合法撤销后创建新提议。`TradeOfferStatus`：OPEN、SETTLED、CANCELLED、DECLINED。`SettlementRecord` 不可变记录：SettlementId、OfferId、实际买卖双方、货币及商品变更对应 ledger/movement 引用、执行者、代表主体、授权依据、权威时间/序号。Offer 与 Reservation 不是同一聚合，由 SQLite 事务保证跨领域原子性。

```mermaid
stateDiagram-v2
  [*] --> OPEN: 创建且商品预留
  OPEN --> SETTLED: 买方接受且原子交割
  OPEN --> CANCELLED: 合法撤销或受信关闭
  OPEN --> DECLINED: 买方拒绝
```

OPEN 必须对应同一卖方头寸、同一目的且剩余量等于交易数量；SETTLED 对应唯一成功结算、该预留全部消费；CANCELLED/DECLINED 对应已释放、无成功结算。不存在已扣款未交割的可提交中间状态；无需 Saga。卖家无权指定买家代扣资产；买家不能修改原价、原数量、卖家或库存位置。

## 3. 事务协议

### 3.1 CreateOffer（T2：Settlement + Inventory）

权威线程开启单事务 → 重验请求键与规范化 payload → 认证卖方及 TRADE_OFFER、双方 ACTIVE、两个账户存在、商品可交易/可存储、仓与头寸、不同 Actor、正数及金额 → 生成 OfferId → Inventory.reserve(purpose=TRADE_OFFER, purposeId=OfferId) → 写 OPEN、操作记录及必要 Outbox → commit 后返回。买方资金此时不预留。拒绝或故障时无残余预留。

### 3.2 AcceptOffer（T2：Settlement + Accounting + Inventory）

```text
one TransactionRunner scope:
  check idempotency key / payload and authenticated buyer
  load offer; if already settled return existing authorized result
  assert OPEN, exact buyer, both active, original seller authorization valid
  verify seller reservation exact purpose, position and remaining
  verify goods and depot; load both accounts; verify funds and checked arithmetic
  fundReservation = accounting.reserve(buyer, totalPrice, TRADE_SETTLEMENT, offerId)
  accounting.consumeTo(fundReservation, seller, totalPrice)
  inventory.transferReserved(offer.goodsReservation, buyer, offer.quantity)
  mark SETTLED; append settlement record and operation result
  write necessary outbox (TradeSettled) in same transaction
commit -> publish result; no nested transaction, no game calls
```

货款预留与消费同事务，提交后没有尚待释放的买方预留；不得将临时预留作为另一个独立扣款动作。买方资金不足拒绝且提议仍 OPEN；卖方商品预留丢失或对账异常视为技术/一致性故障，不自动补货或伪造正常成交。已终态取消的提议拒绝接受；用不同请求键再次接受已经成交的同一提议时，只有授权参与者可查询同一结果，不再产生资产变化。

### 3.3 Cancel/Decline

同事务校验合法执行者、OPEN、具体业务依据与预留 → 释放原剩余量 → 终态及审计 → 提交。系统关闭限定为原提议失效或主体限制/原授权撤销等明确情形，不能伪造交易或转移资产。取消与接受竞态由同一权威线程决定；已提交的 terminal 状态不可重开。

### 3.4 故障及事件

每个顶层经济命令有稳定幂等键（执行者命名空间、业务类型、请求 ID），保存规范化条款/引用，结果只在已知提交后确认。提交前失败整体回滚；提交后响应丢失通过同键/OfferId 查原结果；未知提交按 PERSIST 隔离后核实。重要事实 TradeSettled 使用事务性 Outbox，唯一事件 ID，消费者允许重复投递且幂等；不预建通用事件总线或把发送成功作为资产事务前置条件。Ledger/Inventory/Offer/Settlement/Outbox 共同提交，全部共享同一 executedAt/全局 executionSequence，局部序号区分多记录。

## 4. 状态权威与逻辑存储

| 表候选 | 关键约束 |
|---|---|
| trade_offer | offer_id PK；双方 actor/account FK、位置及商品 FK、数量/价正、goods_reservation_id UNIQUE、状态及历史信息。 |
| settlement_record | settlement_id PK、offer_id UNIQUE FK、实际条款、账本交易和库存流水关联、经济时点/序号。 |
| operation_record | 请求命名空间和键唯一、有效载荷、结果；可用领域专用表等效实现。 |
| outbox | 事件 ID PK、聚合/业务引用、版本、类型、稳定负载、发布/重试状态；不修改业务事实。 |

Accounting 和 Inventory 的状态不能由 Settlement 另存可修改副本；条款、成交快照与审计不是新的余额权威。禁止 Settlement 直接修改其他领域的 SQL 表。所有 Repository 共用 INIT-07 Unit of Work；允许同一事务范围内读现有数据，不允许内层再次开启事务。

## 5. 公开入口、查询与时间

纯 Java 公开用例 CreateTradeOffer、AcceptTradeOffer、CancelTradeOffer、DeclineTradeOffer、QueryMyOffers/QuerySettlement。查询按认证主体、权限与参与方过滤，分页，不暴露其他主体库存。首期可用最小服务端命令/界面（命令名由实现确定）展示对手、商品、数量、总价并明确接受/取消。服务端真实认证身份、事务内重验；请求由统一队列受理，不等待下一经济刻。

M1.6 阶段先在纯 JVM/临时 SQLite 验证，不需要 Item Integration；测试库存及资金只能由隔离 fixture 构造，生产入口在公共运行机制及实际资产来源准备好之前不开放。TIME-01～11：执行时稳定 C，B 未闭合不插入；无自动过期，不为提议设置独立时钟。未来 Market 负责订单与撮合，可能拆出 reusable settlement primitive；M1 不假定其撮合优先级。

## 6. 验收

| ID | 验收内容 |
|---|---|
| SET-T01 | 创建提议仅预留商品；买方接受后双方余额与库存变化正确；货币/商品各自守恒。 |
| SET-T02 | 非指定买方、错误权限、伪造执行者、受限主体、卖方授权撤销、同主体交易、非法商品/仓/数额均拒绝。 |
| SET-T03 | 买方不足拒绝且 OPEN；取消/拒绝释放；重复接受、取消/接受竞争只有一个合法终态。 |
| SET-T04 | 在资金预留、扣款、加款、扣商品、加商品、成交记录、Outbox 每处故障注入，确认全部回滚。 |
| SET-T05 | 真实 SQLite 进程中断：提交前无变更、提交后丢响应同键查询原结果；未知提交隔离。 |
| SET-T06 | 同键异内容拒绝；不同键同提议仍只成交一次；事件重复不重复结算。 |
| SET-T07 | jqwik 随机提议/接受/撤销/转账等序列验证货币/商品守恒及预留一致性。 |
| SET-T08 | ArchUnit 领域依赖正确，无 MC/Market 依赖；公共时间、事务和三模块回归。 |

M1.6 验收只证明内部经济闭环；不得宣称实物交割已安全。最终游戏闭环见 M1.5。
