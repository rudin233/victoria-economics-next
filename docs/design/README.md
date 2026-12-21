# Victoria Economics 设计索引

> [现行基础经济专项](../design/VE-Economic-Foundation-016.md)优先。0.13 起停止闲置衰退，原条文及数据保留追踪。

## 0.18～0.22 隔离试玩

[地下与矿石](VE-Underground-Expedition-018.md) · [工程](VE-Project-019.md) · [货运](VE-Freight-020.md) · [园区](VE-Industry-021.md) · [城市](VE-City-022.md)

[0.20 冻结](../testing/Prototype-020.md) · [0.22 候选](../testing/Prototype-022.md) · [跨资源边界](../decisions/prototype-commercial.md)。参数仅供试玩，未完成人工验收。

## 0.17 多人原型

[实现范围与状态](VE-Multiplayer-017.md) · [双边谈判确认稿](VE-Minimum-Multiplayer-Prototype-017-Proposal.md) · [共享研发确认稿](VE-Shared-Research-Board-Design-Proposal.md) · [试玩与验证](../testing/Prototype-017.md)

## 玩法创意探索

[已确认的六项原则与探索流程](VE-Gameplay-Mechanics-Design-Principles.md) · [十项候选与经济研究问题](../research/gameplay/Mechanics-Backlog.md) · [长期设计参考](../research/gameplay/References.md) · [0.12 归档及未验收项](../development/Prototype-Progress.md)

## 现行实施基线

[总体 V2.0](VE-Server-Design-v2.0.md) · [历史 V1.1](VE-Server-Design-v1.1.md) · [架构概览](../architecture/architecture-overview.md) · [ADR](../decisions/README.md) · [开发约束](../../AGENTS.md)

[公共经济时间 V1.2](../architecture/VE-Economic-Time-Design-v1.0.md) 和 [M1 总体 V1.1](VE-M1-Foundation-Design-v1.0.md) 沿用 V1.0 路径。另见[持久化](../architecture/VE-Persistence-Design-v1.0.md)及[模组集成](../architecture/VE-Mod-Integration-Design-v1.0.md)。

| 工作包 | 现行专项 |
|---|---|
| M1.1 | [Economic Actor V1.0](VE-Economic-Actor-Design-v1.0.md) |
| M1.2 | [Accounting V1.0](VE-Accounting-Design-v1.0.md) |
| M1.3 | [Goods V1.0](VE-Goods-Design-v1.0.md) |
| M1.4 | [Inventory V1.0](VE-Inventory-Design-v1.0.md) |
| M1.5 | [Item Integration V1.1](VE-Item-Integration-Design-v1.1.md) · [历史 V1.0](VE-Item-Integration-Design-v1.0.md) |
| M1.6 | [Settlement V1.0](VE-Settlement-Design-v1.0.md) |

原验收记录见 [INIT-08](../testing/INIT-08-acceptance.md)、[INIT-09](../testing/INIT-09-acceptance.md)、[日历修订](../testing/INIT-09-calendar-v1.1.md)、[M1 收尾](../testing/M1-closeout.md)与[追踪矩阵](../testing/M1-design-traceability.md)。

## Prototype 0.1 本地试玩

[命令、初始场景和可调整参数](../testing/Prototype-0.1.md) · [ADR-008](../decisions/0008-prototype-economic-loop.md)。仅限显式启用的独立测试世界。已接入两家企业、抽象批次、居民消费和定向股权，游戏验收待执行。研究原则与正式运营参数分别维护。

## F1-P0 研究规范与实验

| 入口 | 范围 |
|---|---|
| [FP-01 宏观经济研究 V1.0](VE-Macroeconomic-Research-Design-v1.0.md) | 114 条已确认原则。首期单地区，[世界区域分块图](assets/Region_Map.png)供后续规划 |
| [FP-03 商品与生产研究 V1.0](VE-Goods-and-Production-Research-Design-v1.0.md) | 112 条有正文的原则，51～60 预留。农业、工业、批次与统一商品身份，M1.3 目录不变 |
| [离线实验室](../../research/economic-simulation/README.md) · [A～D 记录](../../research/economic-simulation/RESULTS.md) · [LAB 路线](../../research/economic-simulation/LAB-roadmap.md) | LAB-0.1 基础实验已完成，后续版本与多地区专项待研究 |

[统一商品身份与直接交割方向](../decisions/0007-unified-goods-identity.md)已批准。M1.5 入口仍默认关闭，直接背包交易待专项设计。研究原则与实验参数分开维护。业务实施、参数冻结和游戏验收另行确认。

## 正式玩法与 F0 交付 · 2026-12-17

F0-D01～08 已批准。[F0 已关闭](../testing/F0-closeout.md)。finance 为默认开发目标，[人工联合验收](../testing/F0-finance-acceptance.md)未执行，负责人已批准延期。

1. [核心游戏设计 V2.0](VE-Core-Gameplay-Design-v2.0.md) 保留 FIN 全文及 EXP 映射。
2. [总体设计 V2.0](VE-Server-Design-v2.0.md) 按 V1.1 全文章节编排。
3. [开发路线图 V2.0](../development/VE-Development-Roadmap-v2.0.md) 将 F1 与 F2 联合作为首个金融原型。
4. [冲突与决策追踪](F0-A-decisions.md) 列明正式裁决和专项边界。
5. [M2.1 保留与候选复用](../research/finance-redesign/M2.1-reuse.md) 记录归档分支证据。
6. [F0-B 工程精简](../development/F0-B-recommendations.md) 记录选型和验收条件。

四份输入原件保存在研究目录，原日期、建议路径和提交状态按来源读取。[EXP V1.0](../research/finance-redesign/VE-Core-Gameplay-Design-v1.0.md) · [FIN V2.0](../research/finance-redesign/VE-Core-Gameplay-Design-v2.0.md) · [增量修订提案](../research/finance-redesign/VE-Server-Design-v2.0-Revision-Proposal.md) · [路线原稿](../research/finance-redesign/VE-Development-Roadmap-v2.0.md)

本轮授权的[综合原型](../testing/Prototype-Integrated.md)提前试验创业、生产资产、地区运输与证券交易。仅在隔离测试世界扩展粗铁和通用机床，见 [ADR-009](../decisions/0009-integrated-prototype.md) 及[实验值](../development/Prototype-Temporary-Decisions.md)。正式路线、目录和直接交割审批边界不变。
