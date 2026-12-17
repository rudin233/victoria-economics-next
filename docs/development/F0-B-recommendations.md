# F0-B 工程精简与验证范围

2026-12-17 · F0-D07 已批准独立 finance 配置。[收尾决定](../testing/F0-closeout.md)确立 finance 为默认开发目标。人工验收获准延期，正式运营须另行确认。[总体规范 §3.2](../design/VE-Server-Design-v2.0.md)

## 1. 配置与依赖

[manage.py](../../modpack/manage.py) 按阶段和物理端选择文件。现有 `stable` profile 包含 `foundation`、`industry`、`stable` 三组。[稳定锁](../../modpack/manifests/stable.json) 中 `stable` 阶段目前仅含 squaremap。采用独立 `finance` profile 选择 `foundation` 与 `stable` 两组，逐端断言实际文件，避免以后扩充阶段时误带依赖。

| 物理端 | 预期第三方顶层 JAR | 验证重点 |
|---|---|---|
| 客户端 | LDLib2 | UI 可加载，JEI 与 MezzConfig 缺席，客户端类型隔离 |
| 独立服务端 | LDLib2、YAWP、Forge Config API Port、squaremap | YAWP 依赖闭合，本地地图配置生效，玩家追踪关闭 |

以上不计 VE、游戏、加载器及嵌套库。两端排除 Create、Farmer's Delight、JEI、MezzConfig，暂停 Sable、Create: Aeronautics 和 OpenMap。[实验锁](../../modpack/manifests/experiments.json)、旧 profile、校验值和 [INIT-08 证据](../testing/INIT-08-acceptance.md) 留存。收尾后省略 profile 时选择 finance，历史配置须显式指定。

## 2. 检查项目与退出依据

1. **选择与校验。** 复核 [ADR-004](../decisions/0004-third-party-integration.md) 与 MOD-03、07、08。同步脚本、[整合包指南](../../modpack/README.md)和 `ModpackLockTest` 的阶段组合。核对两端文件名、实际 Mod ID、版本范围、SHA-512、嵌套依赖、缺失强依赖和额外 JAR 拒绝。保留旧锁 8 个稳定文件与实验组回归。
2. **探针和数据包。** [probe.gradle](../../modpack/probe.gradle) 显式读取 LDLib2、JEI、squaremap 编译 API。仅抓取精简组合可能缺 JEI 编译缓存。本次采用独立历史 API 缓存。检查 `ProbeJeiPlugin`、`SquaremapProbe` 的缺席加载，避免将探针 API 打进发布包。隔离旧配方、作物标签和阻断链数据包，验证有无可选组件两种路径。
3. **自动化。** 配置落地后分别运行 `python modpack/manage.py list --profile finance --side client` 和 `--side server`，再用新实例校验 fetch/install。运行 `.\gradlew.bat clean build --no-build-cache`，核查三模块测试、依赖方向、ArchUnit、Jar-in-Jar、测试及探针排除、Git diff。记录真实执行数与跳过项，确认 M1 和时钟回归。
4. **负责人人工。** 新目录、新存档、独立数据库，先按端安装已核验的发行件。开发入口为 `.\gradlew.bat :ve-neoforge:runClient` 与 `.\gradlew.bat :ve-neoforge:runServer`，发行实例按实际加载清单另验。记录登录、UI、地图权限、保护正反例、`/ve_time_status`、正常停止和同存档重启后的账本及时间。探针实例与无探针联合验收分开。详细 YAWP、实际出库和双人结算仍按各自专项记录。
5. **退出。** 任一缺依赖、越权、重复资产、恢复异常或客户端类误加载均记录并暂停切换。保留原配置与原实例，排查后在隔离环境复验。不得在含内容模组的现有世界直接卸载模组或清除存档、账本。负责人依据新证据决定是否允许正式运营。

## 3. F0-C 本地回归记录 · 2026-12-17

Windows，Java 21.0.12，Gradle Wrapper 9.2.1。为保护原构建和历史验收目录，使用本地临时 init script 将根项目与三个子项目的 `layout.buildDirectory` 分别指向 `build/f0-check/root` 与 `build/f0-check/<模块>`。脚本只重定向输出，未修改仓库构建设置。以下命令记录本机实际路径，其他机器使用常规构建入口和独立缓存。

```powershell
.\gradlew.bat -I .gradle/f0-check.init.gradle clean build --no-build-cache --no-configuration-cache --console=plain
.\gradlew.bat -I .gradle/f0-check.init.gradle :ve-neoforge:init08ProbeJar '-PveProbeMods=.gradle/init08-research' --no-configuration-cache --console=plain
$cache = '.gradle/init08-research'
$ve = 'build/f0-check/ve-neoforge/libs/victoria_economics-0.1.0.jar'
python modpack/manage.py list --profile finance --side client
python modpack/manage.py list --profile finance --side server
python modpack/manage.py fetch --profile finance --side both --cache $cache
python modpack/manage.py install --profile finance --side client --cache $cache --instance modpack/run/finance-client --ve-jar $ve
python modpack/manage.py install --profile finance --side server --cache $cache --instance modpack/run/finance-server --ve-jar $ve
```

| 项目 | 本次结果 |
|---|---|
| clean build | 通过，29 项中 25 项执行，4 项 UP-TO-DATE。NeoForm 复用中间缓存。三模块 verifyModuleDependencies、测试和 JaCoCo 均执行 |
| JUnit XML | Core 7、Persistence 78、NeoForge 23，共 108，失败、错误、跳过均为 0。与 [M1 基线](../testing/M1-closeout.md) 按模块一致。含 4 项 ModuleArchitectureTest、SqlitePackagingTest 及扩展至 7 组双端的 ModpackLockTest |
| 发布 JAR | SHA-256 `ebffb2498c0ebca9c7f88ba75903199dca86b8ff29fb98d9e85eb40976bb8b94`。仅强制 Minecraft、NeoForge。Jar-in-Jar 内为 core、persistence 和 SQLite JDBC 3.53.4.0。ZIP 完整性与测试类、探针排除检查通过 |
| 实际安装 | 使用本机已缓存发行件，校验 SHA-512 和 ZIP，客户端 1 个、服务端 4 个上游文件，另加 VE。仅服务端含匹配的地图配置。两端重跑均零复制。损坏缓存和额外 JAR 拒绝通过 |
| 隔离探针 | 独立编译通过。临时目录验证 finance 双端、foundation 服务端、industry 客户端的探针安装组合，覆盖 JEI 与 squaremap 文件存在和缺席，base 缺 LDLib2 时拒绝探针。正式实例无探针 |
| 待人工 | 未启动游戏、未验证真实握手、可选类运行时加载、地图、保护、UI、持久化或双人交易。未运行远程 CI。原 M1.5 延期项单独跟踪 |

[人工验收与操作命令](../testing/F0-finance-acceptance.md) · [返回路线图](VE-Development-Roadmap-v2.0.md)
