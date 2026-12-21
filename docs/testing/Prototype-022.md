# 0.22 综合候选试玩

独立新档，0.20 冻结点 fcde8e9 继续保留，两个版本分开启动。0.22 双端 JAR SHA-256 为 7e00b1de8062b329ba3d10b81eb748fafa2490674804bea26784edcde16bdb48。仅 0.17 UI 已获认可。以下游戏步骤全部待负责人执行。

## 手动启动

Java 21、Minecraft 1.21.1、NeoForge 21.1.268、finance、LDLib2 2.2.48。关闭占用 25565 和 8080 的其他服务。在仓库根目录用 PowerShell 核对新实例。只有负责人手动运行游戏。

```powershell
$server = Resolve-Path modpack/run/prototype-022-server
$client = Resolve-Path modpack/run/prototype-022-client
$client.Path
Get-Content "$server/user_jvm_args.txt"
Select-String -Path "$server/server.properties" -Pattern '^(level-name|online-mode|enforce-secure-profile|server-ip|white-list)='
Get-FileHash "$server/mods/victoria_economics-0.1.0.jar","$client/mods/victoria_economics-0.1.0.jar"
```

只在开关为 `-Dve.prototype=0.22`、世界为 `ve-prototype-022`、两端哈希一致时继续。应为 `server-ip=127.0.0.1`、`white-list=true`、`online-mode=false`、`enforce-secure-profile=false`。仅本机使用，离线身份不能证明真实身份，禁止对外开放。旧版世界与 JAR 留在原处，遇到指纹错误保留目录和日志。

```powershell
Push-Location -LiteralPath $server
try { .\run.bat nogui } finally { Pop-Location }
```

1. 首次生成 eula.txt 后由负责人自行阅读决定是否接受。同意时才在新目录设 `eula=true` 后重启。等待 Done 和经济运行时就绪。
2. 启动器选择打印出的游戏目录和上述版本。乙用另一独立目录及相同客户端 mods，以不同离线名连接 `127.0.0.1:25565`。本机测试服已保留账号记录。控制台 `whitelist list`、`whitelist add 名称`、`op 甲的名称` 按需操作。乙无需 OP。
3. 甲进服执行一次 `/vep init`。乙若已在线，执行 `/vep join`。新账号此后登录自动登记，最多 12 人，每人从初始公共预算一次领取 1000 币。甲已向 1 号农场和 2 号面包厂各投 200，余 600。
4. V 或 `/vep ui` 打开菜单。原有页面先填左侧企业号并刷新。所有写操作先选动作，核对下方草稿，再点左侧确认。更改输入要重新选动作。切页、刷新可放弃草稿。新页每约两秒更新，草稿待确认期间可手动刷新。

检查 ve-prototype-022/datapacks/expedition 下有 pack.mcmeta 和 data/victoria_economics/dimension/depths.json。新服根目录 server.properties 使用 initial-enabled-packs=vanilla,file/expedition、level-type=minecraft:flat、generate-structures=false、spawn-protection=0、pvp=false、gamemode=survival、difficulty=easy。世界生成参数如下。其他新部署须在首次启动前将仓库 modpack/config/expedition 整个目录复制到相应世界 datapacks 中，核对 y79 草地。0.20 冻结目录预置相同数据包，沿用默认自动发现，若首次加载未识别先核对数据包启用列表。勿用其他存档试错。

```properties
generator-settings={"biome":"minecraft:plains","features":false,"lakes":false,"structure_overrides":[],"layers":[{"height":1,"block":"minecraft:bedrock"},{"height":139,"block":"minecraft:stone"},{"height":3,"block":"minecraft:dirt"},{"height":1,"block":"minecraft:grass_block"}]}
```

## 核心闭环（普通玩家）

- [ ] 控制台撤销测试者 OP。按 [0.20 核心路线](Prototype-020.md) 从原木、工具、远征、撤离和实物谈判，做到冶炼、机床、工程、安装、货运与消费。甲使用已有 1 号示范线，不必安装设备。乙和其他自建企业才需安装。新实例从零开始，不带回旧世界物品。0.22 运输草稿另列报价、余量、预计抵达刻和总价，卖方改价需重选。
- [ ] 两人分别持有平原冶炼和机床企业。V → 商业 → 园区，选平原及带星企业，冶炼 ×40、#0，机床 ×1、#30，再开一家 ×1、#20，观察铁锭净额 −10。选供应方，向需求方发邀请。对方选自己的企业查看、拒绝或接受。更新计划清除旧连接。对照报价现货、累计产量及双方库存，再走谈判交 10 锭，确认连接本身无经济结果。
- [ ] 到主世界 (-40,80,72)。商业 → 城市，北朝上，第一行 R，+ 代表共边临路。点格查看范围。乙购 [-3,5] 和 [-2,6]，甲购 [-3,6]。每次个人扣 5 币。测试越权破坏、建造、容器和公路封堵，若允许越权立即停测。先试异主合并，应失败。
- [ ] 乙选 [-2,6]，# 甲在线名，价 8。甲拒绝后乙重报，改价使甲旧草稿失效。甲按 8 确认，检查双方余额、权属和建造权限反转。甲在平原新办面包厂，左侧填企业号，点 [-3,6] 设首角，再选 [-2,6] 绑定。此时后排无路，应被拒绝。
- [ ] 乙清空 [-3,5] 十字，详见[走廊](../design/VE-City-022.md)。捐路二次确认，检查永久丧失私权且无退款。甲刷新后重试矩形。亲自放烟熏炉在 (-30,80,99)，填设备号近处安装。试重叠、转让、解绑和越权安装，均应拒绝。甲申报 ×10、#30，再从西岭采购。对方先直发 80，甲 30 走东岸。核对在途、实际到货、开工、工资和成品。先停产等批次完成，拆设备后再解绑。
- [ ] 卸载重载、正常停服重启。核对已采矿点、谈判版本、在途释放、地权与 YAWP 保护、装置和合作关系。每笔记录经济刻、草稿、变更前后个人资金和企业账、可用货与预留、回执及拒绝原因。出现 PREPARED 或 REVIEW 保留玩家数据与 SQLite，按[交割专项](../design/VE-Underground-Expedition-018.md)处理。

## 可选扩展

- [ ] [原有研发及投资](Prototype-017.md)，检查六向长短箭头、拍卖信息隔离、独占配方实际投产、持股分红。对比股票环图和逐笔成交折线，空历史无假价格。
- [ ] 两种语言和小窗口、全屏、多种 GUI Scale，检查滚动、草稿、图例、项目预算、网络节点与线、负坐标、选择边界。检查多人袭击与离线滞留阻止管理员轮换。
- [ ] 两人同时竞争最后一个空地、最后一批货和共线路径。检查容器、活塞、边界流体、爆炸及其他保护拒绝。只在本机可信环境，发现不一致停测。

## 自动化证据

Windows `.\gradlew.bat clean build --no-build-cache`，31 个任务实际执行。core 12、persistence 133、neoforge 28，0 失败、0 错误、0 跳过。三模块 verifyModuleDependencies 与 ArchUnit 通过。Python `python -B -m unittest discover -s modpack -p 'test_*.py'` 2 项，换目录 research/economic-simulation 11 项通过。日志 %TEMP%/ve22full.log。编译有弃用提示。finance 双端校验 4 / 1 个上游文件，压缩完整性与嵌套 core、persistence、sqlite-jdbc 检查通过，未发现测试类，383 项中英文键一致。两套部署与原身份文件哈希逐一对照，未复制 SQLite 或 EULA。

[0.22 CSV](prototype-022.csv) 源自 CommercialTest.titleTransferAndRoadChangeProduction，独立 SQLite 和四个身份，主线程走廊、标志与玩家动作由测试输入。首售和私人买卖后，乙净付 200 分、甲净付 1300 分，公共增 1500 分。设备 1、持股 20、绑定 2 格。西岭发货前有 144 麦，发出 80+30 后余 34，零运输损耗。甲含运成本 1380 分，工资实际 600 分，30 麦转 10 面包，居民买 5、库存 5，收入 1300 分，利润 310 分。三次总量均 1270000 分。另见 [0.20 CSV](prototype-020.csv)，样本主手只模拟世界侧，真实生产与支付执行领域服务。CSV 均为隔离场景观察点，未做全服全年资产负债实验，不覆盖真实物理保护与渲染。保留[历史压力结果](prototype-016/README.md)。
