# ADR-008 原型 0.1 的隔离与事务边界

2026-12-18 · 负责人授权 Prototype 0.1。以下实现选择仅用于本地测试，参数可调，正式协议与游戏验收待确认。见[试玩与核算说明](../testing/Prototype-0.1.md)。

## 决策

- 本地试玩默认 `online-mode=false`、`enforce-secure-profile=false`。仅在显式启用的 `ve-prototype-01` 独立服，离线 `/vep` 限回环监听和白名单开启。仍核对当前玩家会话、本人操作、初始化 OP 和领域权限。离线 UUID 仅供隔离测试，不能证明账号归属。普通 M1 命令、M1.5 与正式运营认证规则保持原样。
- 在显式启用的独立测试世界中，用同一 SqliteDatabase 加载 M1 清单及五份原型 SQL 资源。结构指纹区分两种模式，不迁移、不自动重建。原型增加地区、企业、股权、批次和活动批次唯一索引。普通世界继续使用原 Schema。原有默认静态恢复入口只识别普通结构，本原型验证范围是原实例正常重启。
- 资金及预留归 Accounting，库存数量归 Inventory，同仓销售归 Settlement，经营授权归 Actor。企业仅保存计划、资产标识及成本核算事实。现金和实物结余从既有账本读取。工资预留使用同一资金预留表，以 `payroll/` 前缀隔离交易 UUID。原型仅允许个人间无对价转账，普通 M1 的 ACC-08 不变。系统售货、采购和居民消费使用互相区分的固定执行者标识，按用途授予 M1 交易权限。
- 初始化在一笔权威事务中完成一次性公共引导、居民财富、创始人资金、两家企业和创始注资、固定资产登记及周期注册。受邀者本人领取剩余公共预算，依赖持久回执去重。股东权利与管理权限分别校验。每笔增发、分红与对应资金变动、回执及事务性事件一同提交。分红任何一方失败整笔回滚。
- 使用 [TIME-04 V1.2](../architecture/VE-Economic-Time-Design-v1.0.md) 的单一时钟。区域滚动任务每轮在既有写线程和边界事务中按完工付薪、消费、开工执行。批次持久化起止时间、人工、工资、投入成本及产出，开工时占用工人和工资，完工时按原记录结算。离线与卸载不冻结合法抽象经营，关服不计新增时间。无主线程等待或世界物品变更。
- 物资只经原型内部生产、M1.6 结算和居民最终消费变动。未引入跨资源生产，未扩展 [ADR-006](0006-practical-item-conversion.md) 或实现 [ADR-007](0007-unified-goods-identity.md) 的直接背包交割。

## 后续验证

[SQLite 闭环测试](../../ve-persistence/src/test/java/com/bbmurloc/victoriaeconomics/persistence/sqlite/PrototypeTest.java)覆盖两名出资者、权限、预算、盈亏、商品与资金对账、故障回滚、重复请求、正常重启和隔离。[命令树测试](../../ve-neoforge/src/test/java/com/bbmurloc/victoriaeconomics/server/PrototypeCommandsTest.java)验证 Brigadier 注册及本地绑定和白名单判断。实际联机、命令反馈、长时间负载和游戏体验仍须人工验证。
