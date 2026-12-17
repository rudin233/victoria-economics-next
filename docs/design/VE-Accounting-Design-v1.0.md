# Victoria Economics Next — M1.2 Accounting 专项设计 V1.0

- 状态：现行 V1.0。定点金额、资金预留和资金守恒已通过核心回归，真实个人零余额开户已通过。 [设计追踪矩阵](../testing/M1-design-traceability.md)
- 基线：main `9981683511dd226a1228078a1a99f6409cbac96d`（INIT-08）。
- 依据：总体设计 EA/INF/ARCH、M1-D01～08、Actor A-01～05、PERSIST-01～16、TIME-01～11、AGENTS.md。
- 范围：单币种货币账户、资金预留、转账、发行/回收记账能力、审计；不设计完整复式财务会计、税收、银行、信用、外汇、货币政策或企业分红。

## 1. 首期业务决策

| ID | 采用方案 |
|---|---|
| ACC-01 | 每服务端存档账本一种数字货币，主世界与殖民地共享，显示名暂用 VE 币，精度为 2 位小数（1 币=100 最小单位）；不设浮点权威金额。名称可仅展示调整，精度不得重解释存量。 |
| ACC-02 | 每个经济主体最多一个货币账户；账户独立 ID，按主体唯一。账户显式幂等开设，零余额起步，不因登录或主体登记自动发钱。 |
| ACC-03 | 账户余额不得为负，不支持透支；总余额包含预留，预留仍属原所有者。 |
| ACC-04 | 资金预留绑定账户、业务类型、业务 ID 和明确数量；支持部分消费/部分释放，剩余为零终态，不自动到期，不转让预留。 |
| ACC-05 | 余额及预留状态是 Accounting 的当前权威；不可变货币流水是同事务产生的历史证据，可全量对账；不允许两个可独立修改的余额来源。 |
| ACC-06 | 普通转账资金守恒，发行与回收为单独受信业务类别，有明确原因、授权、金额及供给总量变化记录。 |
| ACC-07 | M1 首次公共资金引导由负责人配置明确正整数最小单位金额、公共主体来源 ID 和一次性世界级 bootstrap 键，默认关闭/零供给。配置变化不能重复引导；后续发行/回收只提供受控内部记账能力，不开放常规玩家或管理员任意铸币命令。 |
| ACC-08 | 玩家可从自己个人账户向其他 ACTIVE 主体账户发起无对价转账；企业资金的对外转移仅经已批准的交易等具体业务，不因 ACCOUNT_TRANSFER 代理权限允许提款、赠与、分红或自我交易。 |

首期人工联合验收可在隔离世界通过一次公共引导及受信、显式、可审计的测试分配流程为测试参与者准备余额；测试分配只在独立测试夹具/人工测试构建中，不进入运营 JAR。正式公共资金分配、启动玩家补贴和长期货币回收政策不在 M1 内，不据此批准。普通转账允许目标账户接收无需逐笔同意的个人赠与，但目标必须 ACTIVE；禁止转给同一账户的无意义普通转账。

## 2. 模型与不变量

`Money`：不可变 long 最小单位，金额对象非负；命令的支付/预留金额严格正；有符号账本变化量独立表达。解析十进制字符串精确转换，不接受科学计数、NaN、额外小数位；超精度拒绝，禁止隐式四舍五入。`addExact/subtractExact/multiplyExact` 或等效检查；涉及汇总用精确宽类型检查边界。单个账户及世界总货币供给均不得超过 Long.MAX_VALUE 最小单位，实际运营限额后续可收紧。UI 格式化不参与结算。

`Account` 聚合：AccountId、EconomicActorId、totalBalance、reservedBalance（可由活动预留合计派生，若缓存持久化必须同事务一致）。`FundReservation` 独立持久记录/小聚合，避免载入账户全部历史；Account 的变更操作保护跨记录约束，由同资源事务内的公开业务能力执行。`FundReservationId`、purposeType、purposeId、originalAmount、consumedAmount、releasedAmount、remaining、状态。终态 CLOSED；原始数量及已使用、释放历史不得覆盖。

```text
0 <= reserved <= total <= MAX
available = total - reserved
original = consumed + released + remaining
reserved(account) = sum(remaining of active reservations)
ordinary transfer: sum(account balances) before = after
supply = total issued - total retired = sum(account balances)
```

部分使用：从付款账户 total 与 reserved 同减 x，收款账户 total 增 x，reservation consumed 增 x，三者同事务；部分释放：total 不变，reserved 减 x，released 增 x。无权依据业务 ID 之外的预留提款；重复调用同操作键返回原结果，不增加可用额。预留不能使总供给改变。

## 3. 账本

每次资金变更产生不可变 `LedgerTransaction` 和至少相应 `LedgerEntry`。普通转账两条有符号余额变化（-x/+x），同一交易总和为零；发行 +x、回收 -x 并单独改变 supply 元数据，记录发行/回收依据。资金预留/释放不构成货币收入支出，但应有不可变 reservation movement 记录（可作为同一账本事件类型，金额变动为 0）。每条记录保存账户、业务类型、业务引用、请求身份、执行者/代表主体、经济时刻及全局序号、局部序号、精确金额、前后值或可等效重放的信息。不得修改/删除旧记录纠正余额；纠正需另建合法反向业务，不在本期开放通用冲正指令。

初始所有账户 0；历史流水重放到指定稳定执行序号应与当前余额、供给及活动预留一致。对账失败隔离相关经济写入，报告诊断，不自动以流水或缓存覆盖另一方。此账本不是企业资产负债表；不自动确认销售利润、成本或收入类别以外的财务语义。

## 4. 业务用例与权限

| 用例 | 权限/输入 | 原子结果 |
|---|---|---|
| EnsureAccount | 合法 ACTIVE 主体本人/ACCOUNT_OPEN/受信具体登记；actorId、请求键 | 已有或新零账户 |
| Transfer | 个人本人发起、源与目标 ACTIVE；正金额、不同账户 | 两账户与流水同提交 |
| ReserveFunds | 经受信业务用例，具体有效授权、目的及金额 | 可用减少、总额不变 |
| ConsumeFunds | 已成立业务引用、预留 ID、目标账户、金额 | 付款/收款/预留/流水原子变化 |
| ReleaseFunds | 对应业务取消、已成立操作的安全恢复依据 | 可用恢复，未使用余额仍属原账户 |
| Issue / Retire | 受信公共货币业务入口；明确依据与请求键 | 账户、供给、流水同提交；Retire 仅可用资金 |
| Query | 本人或 ACCOUNT_QUERY；受信业务按用途 | 不可变分页摘要；不作为交易授权 |

创建账户不在另一个领域聚合内部完成。其他用例若需自动开设须在外层同一事务明确授权；M1 交易要求双方账户已经开设。普通转账不得使用预留，不从非 ACTIVE 主体进行普通新交易。限制后仅允许原合法操作的安全释放等受控收尾；不得借恢复新建交易。企业代理能否处置资产还由具体业务规则判断，主体授权不是任意资金操作许可证。

## 5. 应用接口与存储

候选：AccountRepository、FundReservationRepository、LedgerRepository、MoneySupplyRepository；Application Service 负责顶层事务，Accounting transaction-scoped API 提供查验、reserve、consumeTo、release、transfer 等，接受已授权业务依据，不嵌套 TransactionRunner，不暴露连接/任意余额 setter。权限和状态在同一写事务内重验。Settlement 使用该 API，不能绕过其不变量直接改 SQL。

| 表候选 | 关键字段 / 约束 |
|---|---|
| account | id PK、actor_id UNIQUE FK、total_minor、reserved_minor CHECK 非负且 reserved<=total |
| fund_reservation | id PK、account FK、purpose_type/id（作用域内唯一对应业务预留）、original/consumed/released/remaining、state、审计；索引 account/state |
| ledger_transaction | id PK、operation key 唯一、kind、business reference、executor/actor、executed_tick、execution_seq |
| ledger_entry | transaction FK、local_seq PK 组合、account FK、signed_delta、余额前后值 |
| fund_reservation_movement | transaction/local_seq、reservation FK、change、remaining、原因 |
| money_supply | 单例、total_minor、bootstrap 状态/依据；一致性校验 |
| operation_record | 命名空间、请求键、规范化有效载荷、结果引用；可与具体业务记录等效合并 |

采用 SQLite INTEGER，防止 SQL 表达式溢出转 REAL：Java 精确计算后绑定已校验值，约束/类型验证作最后防线。保留历史 FK 不级联删除账户、主体及流水。定义当前 schema，无自动迁移、无自动清库。业务状态、账本、操作幂等及必要 Outbox 同事务；响应或发布失败不重复记账。

## 6. 经济时间及执行

所有操作即时在公共稳定 C，执行顺序及时间由权威上下文提供；B 未闭合不插入。流水时间不是请求到达时间；余额读取/决策使用写事务内权威状态。预留不设自动超时，不建立定时器。没有公共运行时只能在隔离测试驱动验证，不开放生产写入口。未知提交隔离、核实 durable operation key 后才恢复；同键不同载荷拒绝。

## 7. 验收矩阵

| ID | 必须验证 |
|---|---|
| ACC-T01 | 金额精度、正数、边界、溢出拒绝；不允许浮点权威结算。 |
| ACC-T02 | 四类主体零账户、重复开设、账户唯一及无自动货币发行。 |
| ACC-T03 | 双方余额及全局供给守恒；个人赠与、企业任意提款拒绝、受限主体拒绝。 |
| ACC-T04 | 预留超额、部分消费/释放、终态重复、错误目的或账户拒绝。 |
| ACC-T05 | 发/回收权限、供给一致、引导只一次、配置改变不重铸；无测试分配后门。 |
| ACC-T06 | jqwik 随机转账/预留/使用/释放/发行回收序列，对账和不变量始终成立。 |
| ACC-T07 | 真实 SQLite 第二次资产写故障、流水写故障全部回滚，未知提交隔离，重启原结果可查。 |
| ACC-T08 | 伪造执行者、跨账户、权限撤销、陈旧快照、同键异内容拒绝；真实 ArchUnit 边界。 |
| ACC-T09 | 与 Actor 的真实事务集成、公共时间顺序、INIT-07/08 回归及构建。 |

不实现商品、市场、利息、费用和工资逻辑；后续业务使用明确金额和合法业务依据调用 Accounting。
