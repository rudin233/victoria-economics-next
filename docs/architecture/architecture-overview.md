# VE 软件架构概览

本文随 INIT-06 落地。业务及已确认架构依据为[总体设计 V1.1](../design/VE-Server-Design-v1.1.md)第 4、5、6、8、9 节。构建、时钟及 M1 状态以 [M1 收尾](../testing/M1-closeout.md) 为准。运行图含未来 Web 和并行计算等目标能力。

## 1. 构建与部署

| 模块 | 职责 | 允许的内部直接依赖 |
|---|---|---|
| ve-core | 领域模型、应用服务、算法、业务端口 | 无 |
| ve-persistence | JDBC、Repository 实现、Schema 初始化、事务 | ve-core |
| ve-neoforge | 游戏入口、网络、UI、世界及第三方适配、运行组装 | ve-core、ve-persistence |

```mermaid
flowchart TD
    N[ve-neoforge] --> C[ve-core]
    N --> P[ve-persistence]
    P --> C
```

依赖箭头是编译依赖，不是业务调用顺序。core 定义需要的端口，外层实现并在启动阶段组装。不得通过静态全局容器隐藏反向依赖。

当前环境为 Java 21、Minecraft 1.21.1、NeoForge 21.1.268、Gradle 9.2.1、ModDevGradle 2.0.150、Parchment 2024.11.17（MC 1.21.1）。版本以[版本目录](../../gradle/libs.versions.toml)和 [Wrapper 配置](../../gradle/wrapper/gradle-wrapper.properties)为准。开发运行使用 `additionalRuntimeClasspath`，发布使用 `jarJar`。两个内部库具有独立的 Java 模块名，并与 SQLite JDBC 一起嵌入单一 VE 发布 JAR。INIT-07 自动化已验证打包后的驱动发现及原生库加载，独立游戏服务端发布 JAR 已获负责人确认。详见[多模块构建 ADR](../decisions/0001-gradle-multi-project.md)和[验收记录](../testing/INIT-08-acceptance.md)。

## 2. 领域与软件包

Gradle 模块是技术边界；DDD 限界上下文是业务边界。按业务领域组织 core，如 `actor`、`accounting`、`inventory`、`market`；按复杂度选用 `domain`、`application`、`api` 等子包，不预建所有空包。持久化实现放 persistence，游戏集成放 neoforge。具体领域边界及接口待专项建模。

- Domain：维护本领域状态和不变量，不直接访问世界、数据库或网络。
- Application：编排用例、授权、事务及端口调用，不以自身替代领域不变量。
- Ports：描述业务需要的外部能力；Repository 是典型端口。
- Adapters：转换 Minecraft/第三方类型、执行 SQL、网络序列化等；业务核心不感知实现技术。
- 领域间通过公开业务接口、命令与事件协调，不能直接操作其他领域内部状态。

## 3. 运行架构

```mermaid
flowchart TD
    MC[Minecraft / LDLib2] --> GA[游戏适配]
    WEB[未来 Web] --> WA[Web 适配]
    GA --> Q[有界命令队列]
    WA --> Q
    Q --> E[权威经济执行线程 / 应用服务]
    E --> D[领域核心]
    E --> DB[事务与持久化]
    E --> S[不可变快照]
    S --> W[计算线程池]
    W --> Q
    E --> R[派生查询与事件]
```

M1 已实现游戏命令适配、有界队列、权威经济写线程、SQLite 事务及公共时钟。Minecraft 主线程操作世界、实体、方块和实际库存；网络线程解析请求；调度线程触发周期；单一权威经济线程负责经济状态变更和提交；并行计算不直接写经济状态。跨线程传递命令、结果和不可变快照；有界队列饱和时明确拒绝未受理请求，不静默丢弃已受理命令。工作线程返回结果需复核状态版本和业务条件。不得双向阻塞；关服要停止接收、协调在途任务并关闭资源，具体协议在实现阶段设计。

经济时间与游戏 Tick 区分。经济周期具唯一标识和持久化完成记录，重启不得重复结算。周期长度、停机不补算和权威事件排序遵循公共经济时间 V1.1。

## 4. 状态权威与事务

| 状态 | 权威来源 |
|---|---|
| 世界、实体库存、Create 机器 | Minecraft / Create 存档 |
| 实际区域几何及保护 | 经验证的世界保护适配器，优先 YAWP（专项待验收） |
| 行政及经济区域、逻辑空间实例、空间登记关联 | Territory |
| 殖民地地图定义、世代业务生命周期及临时矿业经营权 | Mining / Resource Supply |
| 实际地图与物理绑定 | Minecraft / 世界适配层 |
| 主世界合法房地产权利、合同和住房供给 | Real Estate |
| 经济主体、人口、合同、市场、金融 | VE 对应领域及其持久化 |
| 货币账户 | VE 自研统一货币账本 |
| 经济库存 | Inventory 领域 |
| 注册物品和配方 | Minecraft Registry / 生效配方 |
| 地图、Wiki、缓存 | 派生展示，不是资产权威 |

T1 单领域与 T2 同资源跨领域：使用同一个数据库事务，不能让多个 Repository 独立提交破坏原子性。T3 世界/独立模组资源与 T4 长期业务：持久化操作标识、状态机、预留、幂等和恢复；补偿必须符合领域规则。SQLite 事务无法原子覆盖 Minecraft 存档。M1.5 采用经批准的实用型协议并保持默认关闭。 [ADR-006](../decisions/0006-practical-item-conversion.md)

SQLite + JDBC + WAL，优先在同一数据库内保留频繁联动的经济数据。INIT-07 使用 FULL、外键约束和 5000 毫秒 busy timeout，由独立写线程管理事务和快照。开发期初始化和校验当前 Schema，兼容库重启保留数据。详见[持久化设计](VE-Persistence-Design-v1.0.md)和[连接、事务及 Schema ADR](../decisions/0003-sqlite-persistence.md)。未来重要事件与业务状态同事务写入 Outbox，提交后可靠发布，消费者允许重复投递并幂等处理。

## 5. 技术集成与后续边界

YAWP、Create、Farmer's Delight、LDLib2、JEI 和 squaremap 的发布文件已锁定，负责人已确认稳定包基础联机和主体模组基础功能。OpenMap、Sable 和 Create: Aeronautics 使用隔离实验配置。候选设备、工序及启用条件留待专项设计。未经批准不得开放首期农业自动化。Web 与游戏共享同一权威业务运行实例，地图/Wiki 负责展示与知识。见[第三方集成规范](VE-Mod-Integration-Design-v1.0.md)。

INIT-04 独立服务端发布 JAR 加载与 INIT-07 游戏内持久化验证均已由负责人在 INIT-08.5 确认通过。跨资源安全和真实服务器性能也须专项验收。见[人工验收指南](../testing/INIT-08-acceptance.md)。

## 公共经济时钟

INIT-09 排在 M1 前，为后续领域提供单一账本时间、预约任务和事务调度。稳定位置 C、已接受目标 T、活动边界 B 与亚刻余量随账本持久化。调度与即时命令使用同一个 SQLite 写线程，定时线程只传递信号。B 打开时，查询诊断会明确标识可能已提交的部分进度，各领域仍需设计自身结算与跨资源协议。2026-12-10 已确认 TIME-04/07 修订：15 日/月、45 日/季度、180 日/年，四季各 45 日；作物自然生长可按统一经济时钟惰性补算，不补人工或机器产量。日历版本 2 与 ET-15 已验收；作物惰性补算归 M3.1。见[时间规范 V1.1](VE-Economic-Time-Design-v1.0.md)与[ADR-005](../decisions/0005-economic-time.md)。
