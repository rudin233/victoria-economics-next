# AGENTS.md — Victoria Economics

适用范围：`victoria-economics-next` 整个仓库。本文是开发代理的项目级工作约束，不是新的业务策划。更深层目录的 AGENTS.md 可以细化当地要求，但不得绕过已确认的全局架构和安全边界。

## 1. 开始任务前

- 检查当前工作目录、Git 分支、工作区及相关代码；不要覆盖用户尚未提交的修改。
- 阅读[总体设计 V2.0](docs/design/VE-Server-Design-v2.0.md)、[核心游戏设计 V2.0](docs/design/VE-Core-Gameplay-Design-v2.0.md)与[公共经济时间 V1.2](docs/architecture/VE-Economic-Time-Design-v1.0.md)，并按任务查阅[架构概览](docs/architecture/architecture-overview.md)、[编码规范](docs/development/coding-conventions.md)、[开发流程](docs/development/development-workflow.md)和[测试策略](docs/testing/testing-strategy.md)。
- 以用户最新明确确认的决定为准；如与现有文档或实现冲突，指出冲突并按授权范围处理，不得自行认定新业务规则。旧版 VE 与 COCAserver 仅为参考，不能直接继承其全部机制。
- 仅完成当前授权阶段。发现范围外问题时记录并报告；确需扩大范围或改变已确认架构时先取得批准。

## 2. 工程边界

- Java 21，Minecraft 1.21.1，NeoForge 21.1.x，Gradle Wrapper + ModDevGradle；版本由实际构建文件及 Version Catalog 管理。未经批准不升级核心工具链、不新增强制依赖。
- `ve-core`：纯 Java 领域、应用服务和端口，不依赖 Minecraft、NeoForge、第三方 Mod、SQLite JDBC 或其他适配模块。
- `ve-persistence`：依赖 core，负责 Repository、开发期 Schema 初始化和事务。数据库结构管理遵循[持久化设计](docs/architecture/VE-Persistence-Design-v1.0.md)。该模块不得依赖 NeoForge 模块或 Minecraft。
- `ve-neoforge`：依赖 core 和 persistence，负责 Mod 入口、运行时组装及游戏适配。禁止反向依赖和循环依赖。
- 采用模块化单体、DDD、按业务领域组织软件包、端口与适配器。避免为形式创建空层、无用接口和全局工具类。一个业务状态只有一个权威来源。
- 内部库通过现有开发运行类路径及 Jar-in-Jar 方案部署；保持单一 VE Mod JAR，测试依赖不得进入发布包。客户端专属类型不得被独立服务端加载。

## 3. 经济正确性与线程

- 经济状态只能经过权威经济执行路径修改。游戏世界操作遵循 Minecraft 主线程及外部 API 的线程约束；并行计算只处理不可变快照，返回结果须重新校验。禁止阻塞主线程等待长事务，避免双向等待。
- 普通交易必须保证资金、商品守恒和资产归属；金额使用明确精度的定点整数。不得重复扣款、交割、发工资或使用预留。
- 同一事务资源内原子提交，失败回滚；跨世界或独立模组资源必须有可恢复、可审计、幂等的协议。未设计安全交割前不得上线相关功能。
- SQLite/JDBC/WAL 与 Repository 为持久化路线；重要业务事件采用事务性 Outbox。不要把内存状态或派生缓存当作账本权威。
- 禁止未经授权发明人口、定价、资源刷新、融资、生产配方及成本规则。农业、矿业允许经专项批准的抽象经营，玩家劳动自愿。工业采用自由建筑、预制设备及抽象生产。具体业务另批。TIME-04 区分独立抽象活动、自然进度补算和实际劳动及机械，禁止给未运行的机械或人工补产。
- VE 管理经济资产和经营状态，Minecraft 管实体世界，YAWP 管保护，地图与 GUI 只展示或交互。M1.5 风险接受仅限已批转换协议。

## 4. 验证与交付

- 所有本地开发、原型试玩及人工验收服务端默认使用 `online-mode=false` 和 `enforce-secure-profile=false`。新建、重新部署或更新实例时必须保留并核对这两项，不得自动恢复在线认证。按[本地部署说明](modpack/README.md#本地测试服务端)操作，禁止将离线身份当作已认证身份或用来补记在线验收。正式对外运营服务端不受此规则约束。

- 每次修改执行适用的编译、测试、依赖检查和 Git diff 检查；经济变更增加正常、拒绝、边界及必要故障恢复测试。构建和报告必须真实，不得将空扫描、跳过或模拟验证写成完整验收。
- **禁止开发代理自动启动 Minecraft 客户端、独立服务端、GameTest Server，禁止使用 Computer Use 操作游戏。** 游戏运行、实际玩法及视觉验收由项目负责人手动执行；只提供命令、检查标准并分析用户提供的日志。
- 不因方便测试而降低生产规则、关闭安全检查或绕过权限。测试用临时探针须清理；不提交缓存、日志、运行存档、数据库、个人 IDE 配置、凭据或构建产物。
- 修改架构须更新 ADR；修改业务规则须更新相应设计文档（仅在获授权时）；同步更新 README 或相关测试说明，不把未实现功能写成已上线。
- **未经本次明确授权不执行 Git Commit、Push、合并、强制推送、删除分支或修改远程仓库设置。** 获准提交时先检查范围及测试状态，不把无关修改一起提交。
- 最终报告包括修改清单、实际执行命令与结果、跳过项目、风险、人工验收事项、Git 状态。不能访问环境或执行验证时如实说明。

## 5. 常用入口

- Windows 根工程：`.\gradlew.bat clean build`。
- 独立测试：`:ve-core:test`、`:ve-persistence:test`、`:ve-neoforge:test`。
- 人工游戏启动任务：`:ve-neoforge:runClient`、`:ve-neoforge:runServer`。
- finance 是金融版默认开发配置。负责人已批准延期[人工联合验收](docs/testing/F0-finance-acceptance.md)，不阻塞离线研究。正式运营仍需补验并获负责人确认。
- INIT-08 最低人工验收已完成，后续范围见[验收记录](docs/testing/INIT-08-acceptance.md)。

当前规则的详细解释见 `docs/`；本文件不取代用户对具体业务的批准。
