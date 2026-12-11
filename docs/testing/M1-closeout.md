# M1 阶段收尾

M1 集中开发完成。核心经济自动化验收通过。负责人已确认实际铁锭入库及跨重启幂等性，批准延期其余人工验收。此基线可用于 M2 领域设计。实体转换保持默认关闭，常规运营启用须另行批准。

## 交付和规范

| 工作包 | 最终规范和交付状态 |
|---|---|
| INIT-09 | [公共经济时间 V1.1](../architecture/VE-Economic-Time-Design-v1.0.md) 保留原路径。日历版本 2、单一时钟、C/T/B、全局执行顺序和旧版账本拒绝均已回归，ET-15 人工通过。 |
| M1.1 | [Actor V1.0](../design/VE-Economic-Actor-Design-v1.0.md) 身份、状态和最小权限。代表性 SQLite 测试及单玩家在线认证、本人主体创建通过。 |
| M1.2 | [Accounting V1.0](../design/VE-Accounting-Design-v1.0.md) 两位定点金额、零账户、预留、转账、守恒和原子提交自动化通过，个人零余额开户人工通过。 |
| M1.3 | [Goods V1.0](../design/VE-Goods-Design-v1.0.md) 四种标准商品、目录冻结及定义指纹自动化通过，标准铁锭实际入库通过。 |
| M1.4 | [Inventory V1.0](../design/VE-Inventory-Design-v1.0.md) 所有者、位置、商品头寸及预留在 SQLite 验证，本人实际库存查询、入库和重启保留通过。 |
| M1.5 | [Item Integration V1.1](../design/VE-Item-Integration-Design-v1.1.md) 与 [ADR-006](../decisions/0006-practical-item-conversion.md) 为现行协议。入库、出库、重放和失败处理有自动化覆盖，正常入库与跨重启同请求重放人工通过。 |
| M1.6 | [Settlement V1.0](../design/VE-Settlement-Design-v1.0.md) 双边提议、事务内重验和 SQLite 原子结算已自动化验收，覆盖 13 个注入写点、提交前后进程退出及两种未知提交情形。双玩家游戏成交延期。 |

上位规范为[总体设计 V1.1](../design/VE-Server-Design-v1.1.md)、[M1 总体 V1.1](../design/VE-M1-Foundation-Design-v1.0.md)、[持久化 V1.0](../architecture/VE-Persistence-Design-v1.0.md)及[模组集成 V1.0](../architecture/VE-Mod-Integration-Design-v1.0.md)。收尾核对生产入口、领域逻辑、SQLite 约束与测试，同步了 Inventory 对出库扣减顺序的说明。此次收尾修改文档，沿用工作区现有实现及测试。逐条覆盖与欠项见 [追踪矩阵](M1-design-traceability.md)。

## 最终回归与制品

Windows 11，Java 21.0.12，项目 Wrapper 锁定 Gradle 9.2.1。通过临时 Gradle init script 在项目配置前将各模块的 `layout.buildDirectory` 指向 `build/m1-closeout/<模块>`，根项目输出指向其中的 `root` 子目录。原验收快照保留。

```powershell
java -version
.\gradlew.bat --version
$closeoutInit = Join-Path $env:TEMP 've-m1-closeout-build.init.gradle'
.\gradlew.bat -I $closeoutInit clean build --no-build-cache --no-configuration-cache --console=plain
git diff --check
git diff --cached --check
```

构建成功，29 个任务中 25 个执行，4 个显示为 UP-TO-DATE。NeoForm 工具链中间产物使用已有缓存。三模块的生产编译、测试、`verifyModuleDependencies` 和 JaCoCo 均实际执行。JUnit XML 合计如下，数量与此前 108 项基线一致。

| 模块 | 测试 | 失败 / 错误 / 跳过 |
|---|---:|---:|
| Core | 7 | 0 / 0 / 0 |
| Persistence | 78 | 0 / 0 / 0 |
| NeoForge | 23 | 0 / 0 / 0 |
| 合计 | 108 | 0 / 0 / 0 |

各模块 JUnit XML 在 `build/m1-closeout/<模块>/test-results/test/`，JaCoCo HTML/XML 在对应的 `reports/jacoco/test/`。ArchUnit 对三模块的非空生产字节码及 M1 领域依赖方向完成扫描。Python 检查发布包、嵌套包、Gradle 产出的 Java 21 类及测试类清单，确认 Mod 元数据、一条 Access Transformer、两份内部 Jar-in-Jar 及 SQLite JDBC 3.53.4.0，排除测试框架、测试类和探针。打包测试在 JVM 模块路径加载套件及原生驱动并连接 SQLite。

- 发布包 `build/m1-closeout/ve-neoforge/libs/victoria_economics-0.1.0.jar`。
- SHA-256 为 `ebffb2498c0ebca9c7f88ba75903199dca86b8ff29fb98d9e85eb40976bb8b94`，与负责人实测的历史 JAR 字节一致。
- Git 已跟踪差异、暂存差异与新增文件的空白检查通过。仓库 Markdown 的 173 个相对链接（含 7 个标题锚点）已校验。
- 本轮未启动 Minecraft 客户端、独立服务器或 GameTest Server，未运行 Linux 云端 CI。人工证据来自负责人的服务端日志、截图和确认。

## 人工证据与延期

ET-15 通过空服推进、昼夜命令、10/20/40 TPS 常规波动和同世界启停。正常关服保存至 T=652，重启 C=T=652，保留时间余量，停机不补算。观察区间包含短暂切换。 [ET-15 实际记录](INIT-09-acceptance.md#et-15-独立服务端人工通过)

负责人复用隔离世界，完成在线认证开户、库存查询及正常入库。实体铁锭从 8 到 5，经济铁锭从 0 到 3，预留保持 0。正常重启重放返回原 Operation ID 及 `CLOSED/FINALIZED`，数量保持 5 和 3。真实出库及拒绝分支、独立掉线、双玩家交易及权限隔离、联合闭环、目录 reload、整合包进一步兼容和关闭开关实测均延期。各项已有自动化、静态或尚未验证的范围见 [联合验收](M1-acceptance.md)。

## 风险与后续边界

- SQLite 内部严格原子，正常转换保持守恒。跨资源转换优先防止复制，入库先移除实体物品再入账，出库先扣减经济库存再发放，每名玩家仅允许一个在途操作。未知结果保留记录，禁止自动重复发放、扣除或补偿。管理员按操作 ID 核实并执行经批准的补偿。
- 极端故障可能造成暂时物品损失；硬件持久性、独立回档及第三方直接写库存超出 V1.1 的保证。服务器主线程仍承担一次玩家保存与有界回读，生产负载下的延迟和保护阈值尚未实测。历史 V1.0 的全局隔离、存档和恢复证据保留为 [NO-GO 试验](M1.5-feasibility-spike.md) 与 [存档研究](M1.5-storage-research.md)。
- `balance/stock/offers` 仍走统一写事务并使用序号。审计可用业务记录与执行序号核对，通用请求回执尚未统一关联执行者及流水。结算事件意图已在事务内持久化，外部投递和幂等消费尚待实现。Actor 状态组合与授权审计未穷尽，资金回收的独立回归覆盖有限。
- M2 复用现有权威主体、资产服务、SQLite 事务和公共时间。首次接入领域到期任务前，验证目录和领域前置状态先于相关任务恢复。新业务规则走专项设计，旧 VE 与 COCAserver 保留为参考。

## 提交范围

`main`、HEAD、本地 `origin/main` 与 `git ls-remote origin refs/heads/main` 核对为 `b3a141e64ce9d2d30176394b120fbb6f8e5872f9`。建议将三模块生产源码、资源、测试、模块 Gradle 配置、README 和本阶段设计/验收文档纳入一次 M1 基线提交。测试源集的必要夹具与历史 NO-GO 回归属提交范围。运行日志、测试世界、SQLite 数据库及 sidecar、备份、构建输出、缓存、IDE 私有设置不入提交。暂存区为空，等待负责人授权。

建议提交消息 `feat(economy): complete M1 economic foundation and practical item integration`。
