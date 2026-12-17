# Victoria Economics Next — M1.4 Inventory 专项设计 V1.0

- 状态：现行 V1.0。头寸、保管、预留和同仓守恒已通过核心回归，本人库存查询与入库持久化已实测。 [设计追踪矩阵](../testing/M1-design-traceability.md)
- 基线：main `9981683511dd226a1228078a1a99f6409cbac96d`。
- 依据：INF-03～07/12、M1-D01～08、Actor、Goods、Accounting（仅参考共同语义，不直接依赖）、PERSIST、TIME。

## 1. 业务决策

| ID | 首期采用 |
|---|---|
| INV-01 | 按 `(ownerActorId, locationId, goodId)` 唯一库存头寸划分一致性边界；不是按主体载入全部库存或按仓库载入所有所有者。 |
| INV-02 | 每服务端存档账本一个固定、受信登记的逻辑公共交割仓 `M1_DEPOT`，绑定独立 StockLocationId 和公共保管主体；无物流路线、自动搬运、仓储收费或容量经营。实际物品入口只允许关联该仓的经配置批准服务端入口。 |
| INV-03 | 所有权、位置、保管独立；交易在同一仓内改变所有者，不改变位置/保管；保管人不自动拥有资产处置权。 |
| INV-04 | 总量、预留、可用均为整数 long 单位；每头寸及同商品全世界经济库存总量不超过 Long.MAX_VALUE；无负库存、隐式补货或小数。 |
| INV-05 | 商品预留绑定头寸、业务类型、业务 ID；可部分使用/释放，保留原数量及历史，不自动过期，不可跨所有者、商品或位置使用。 |
| INV-06 | 普通转移保持商品总量；仅明确合法来源/去向业务可增加/减少存量，M1 正式支持经安全验收的入库/出库，生产消费留待后续。 |
| INV-07 | M1 不开放任意赠送商品、远程移动、保管人任意提货、管理员直接改库存；Settlement 和 Item Integration 使用内部受控接口。 |

固定仓是最小闭环设计选择，不等于所有物理商品都位于同一 MC 箱子。经济库存采用数据库数量存储，不另保留一份可取出的实物。M1 只允许同仓交易，不能将远程实体入口当作免费物流。未来多仓与运输只扩展位置记录与合法转移用例，不改变所有权/保管定义。

## 2. 模型与状态权威

`StockPosition` 聚合候选，持有 `StockPositionId`（稳定 ID，可用组合键等效）、owner、location、good、total、reserved。`StockLocation` 记录独立位置 ID、保管 ActorId、状态，首期固定，不允许玩家任意删除或移动。`GoodsQuantity` 非负整数；业务数量必须正；`GoodsReservation` 独立小聚合/记录，依赖头寸与目的，避免巨大历史集合。头寸总量变为零保留 ID 和历史，避免旧预留/流水悬空。未存在头寸的查询可明确表示零持有（与存在性区别）；只有合法入库/交割接收方才创建。

```text
0 <= reserved <= total <= MAX
available = total - reserved
original = consumed + released + remaining
reserved(position) = sum(remaining for that position)
ordinary ownership transfer: sum(total for each GoodId) unchanged
world economic total = legal credits - legal debits
```

转移预留：源 total、reserved 同减 q，目标同仓同 GoodId 头寸 total 加 q，预留 consumed 加 q；释放只减少 reserved。无预留普通转移若将来获准，亦只使用 available。预留本身不转移所有权。入库后增加未预留可用量；按 [M1.5 V1.1](VE-Item-Integration-Design-v1.1.md)，出库在实体发放前于同一 SQLite 事务内保留并消耗出库预留，同时登记回退容量。其他业务的预留保持独立。世界数量统计仅指经济库存，不等于全部世界物品；物理世界另有自己的状态，不能将自然产出视为 VE 创造。

## 3. 用例和公共接口

| 用例 | 业务依据与效果 |
|---|---|
| QueryStock | 本人/STOCK_QUERY 或受信指定业务，按所有者、仓、商品分页；不可变摘要。 |
| ReserveGoods | 合法交易提议或物品出库操作；绑定 purpose、头寸和 q；available 足够。 |
| ReleaseGoods | 原业务取消或可验证的未应用跨资源操作；只释放剩余。 |
| TransferReserved | 已合法成立的 Settlement 指令；源预留、目标所有者、同仓、同商品；原子交割。 |
| CreditFromItemDeposit | 指定唯一出入库操作、经验证持久物品扣除证据；增加目标个人头寸一次。 |
| DebitForItemWithdrawal | 在授权事务为指定出库操作扣减并消费该预留一次，随后才发放。已确认未变更时，按同一操作返还扣减数量。 |

M1.4 可实现内部接口并用隔离夹具测试来源业务；不得提供公开随意 credit/debit。调用方的业务权限和资产所有权均须复核。受限主体的原业务释放/必要技术收尾由窄权限恢复者执行；不能再开新交易或出库。库存不调用 Accounting 或 Minecraft API。顶层用例/协调者开启事务，内部 Inventory API 参与既有 Unit of Work。权威写事务内加载头寸、预留、目录与主体状态，拒绝超额或非法目的；不因查询结果预先显示成功而授权。

## 4. 持久化、历史、对账

主世界与殖民地共享账本及库存资产体系。殖民地新增或地图轮换不复制 `M1_DEPOT`；实际世代位置失效不消灭资产，保留历史引用并由相关领域依法处置。

| 表候选 | 关键字段/约束 |
|---|---|
| stock_location | location_id PK、稳定 code UNIQUE、custodian_actor_id FK、状态；M1 仅一个合法仓。 |
| stock_position | id PK、owner_actor_id FK、location_id FK、good_id FK、total/reserved INTEGER CHECK，owner/location/good UNIQUE。 |
| goods_reservation | id PK、position FK、purpose_type/id、original/consumed/released/remaining、状态、唯一业务关联。 |
| inventory_movement | id 或 operation+local_seq PK、kind、position、good、数量有符号变化、预留变化、业务引用、执行者与代表主体、经济时点及全局序号；不可变。 |
| goods_supply | 每 GoodId 的经济库存总量，作为上限检查的事务内汇总/可等效重算；与来源去向流水一致。 |

所有头寸与预留、movements、操作结果及必要 Outbox 同一事务提交。可按记录重放余额与预留；不得依靠第二份库存系统。严格检查整数溢出，避免 SQL REAL；FK 与 UNIQUE 作数据库最后防线，领域验证独立。普通转移为两条数量相反的流水；合法增加/减少必须关联来源/去向类型及唯一操作 ID，不把预留释放误记为产出。对账不一致隔离并报告，不自动“补发”。Schema 遵守当前定义、不自动迁移/删除。

## 5. 时间及恢复

即时库存操作在公共 C、同一事务共享 executionSequence；同刻多个操作仍有确定顺序。禁止 B 未完成时插入普通写入，禁止自行定时清理预留。查询可能读取 B 中部分提交数据，须遵守公共快照标识。取消与消费的竞争由权威序列及当前状态裁决。未知提交不盲重试；按操作键查询持久结果。库存没有跨世界回滚能力，入库确认和出库结案须取得 M1.5 V1.1 的正式文件证据。结果未知保留操作及容量，不从数据库失败推断物理操作未发生。

## 6. 验收

| ID | 验收内容 |
|---|---|
| INV-T01 | 同所有者/仓/商品唯一、独立位置/保管、合法 GoodId 与主体；未授权仓和未知商品拒绝。 |
| INV-T02 | 数量精确、非负及溢出；库存不足、超预留、错误 purpose 拒绝。 |
| INV-T03 | 部分消费、释放、终态重放；转移保留位置保管、所有权正确、商品总量守恒。 |
| INV-T04 | 受限主体原业务安全释放；企业和个人严格隔离、保管人不可越权。 |
| INV-T05 | 源/目标写入或审计故障全部回滚；真实 SQLite 重启、外键、唯一约束与幂等验证。 |
| INV-T06 | jqwik 随机合法转移/预留/释放/受控信用扣减序列；按 GoodId 对账。 |
| INV-T07 | 无直接 Accounting、MC/JDBC 依赖；公开接口不能任意铸造商品，测试夹具隔离。 |


## 7. M1.5 扩展约束

为确保已扣除实体物品的入库最终能够入账，M1.5 可按 [Item Integration V1.1](VE-Item-Integration-Design-v1.1.md#执行和异常) 增补 Inventory 所有的 pending-in capacity claim。它不是商品、不可交易，不影响可用量；所有会增加目标头寸或世界商品总量的路径须在写事务内检查包含活动 claim 的容量上限。入库准备阶段保留容量、最终信用同事务消费容量、可靠取消同事务释放；不得引入 Inventory 对 Item Integration 的反向依赖。M1.4 可先实现不含真实转换的库存内核，M1.5 增补后执行全套库存回归。
