# 0.20 独立冻结试玩

Windows 本机构建 clean build --no-build-cache，三模块依赖检查和 12 + 128 + 27 项 JVM 全过，无跳过。Python 部署 2、经济 11。构建日志在本机 %TEMP%/ve20full.log。finance 锁文件验证服务端 4、客户端 1。双端 SHA-256 均为 4f9542a90d4cc569e897227fbe4964a1677ea880f08acf72009af688c9aa123f。后续版本不能打开本世界。

## 手动启动

Java 21、Minecraft 1.21.1、NeoForge 21.1.268、finance、LDLib2 2.2.48。关闭占用 25565 和 8080 的其他服务。在仓库根目录用 PowerShell 核对新实例。只有负责人手动运行游戏。

```powershell
$server = Resolve-Path modpack/run/prototype-020-server
$client = Resolve-Path modpack/run/prototype-020-client
$client.Path
Get-Content "$server/user_jvm_args.txt"
Select-String -Path "$server/server.properties" -Pattern '^(level-name|online-mode|enforce-secure-profile|server-ip|white-list)='
Get-FileHash "$server/mods/victoria_economics-0.1.0.jar","$client/mods/victoria_economics-0.1.0.jar"
```

只在开关为 `-Dve.prototype=0.20`、世界为 `ve-prototype-020`、两端哈希一致时继续。应为 `server-ip=127.0.0.1`、`white-list=true`、`online-mode=false`、`enforce-secure-profile=false`。仅本机使用，离线身份不能证明真实身份，禁止对外开放。旧版世界与 JAR 留在原处，遇到指纹错误保留目录和日志。

```powershell
Push-Location -LiteralPath $server
try { .\run.bat nogui } finally { Pop-Location }
```

1. 首次生成 eula.txt 后由负责人自行阅读决定是否接受。同意时才在新目录设 `eula=true` 后重启。等待 Done 和经济运行时就绪。
2. 启动器选择打印出的游戏目录和上述版本。乙用另一独立目录及相同客户端 mods，以不同离线名连接 `127.0.0.1:25565`。本机测试服已保留账号记录。控制台 `whitelist list`、`whitelist add 名称`、`op 甲的名称` 按需操作。乙无需 OP。
3. 甲进服执行一次 `/vep init`。乙若已在线，执行 `/vep join`。新账号此后登录自动登记，最多 12 人，每人从初始公共预算一次领取 1000 币。甲已向 1 号农场和 2 号面包厂各投 200，余 600。
4. V 或 `/vep ui` 打开菜单。原有页面先填左侧企业号并刷新。所有写操作先选动作，核对下方草稿，再点左侧确认。更改输入要重新选动作。切页、刷新可放弃草稿。新页每约两秒更新，草稿待确认期间可手动刷新。
检查世界 datapacks/expedition 已预置，超平坦草地顶层 y79。初始化后控制台 deop 试玩账号，确认生存、非和平。仅手动测试，未运行游戏。

## 核心闭环（待验）

1. 甲乙可各经营多企，最好另加丙丁。V 创业，×20 股、# 填名称，平原 x 在 -128 至 127，乙建冶炼厂、丙机床厂、丁面包厂。企业页购基础套件，记设备号。先用入口原木制作工具，草地下挖石，骨粉催草取得种子种麦，九麦制草捆。原木和熔炉合烟熏炉，另留粗铁烧铁锭制作高炉和锻造台。四者依次为农场、面包、冶炼、机床标志。在实心地面亲自放置，顶部留空，近处填设备号安装，检查企业、设备与库存。
2. (0,80,0) 附近 V 商业 → 远征，确认进出。两人看相同矿脉，留一人在深处等预警和袭击。石镐采粗铁 20 和煤 10，原路撤回。交割在地表入口，主手单槽无附加组件，×数量、单价 0.40，点乙公司。乙还价 0.30，甲接受，乙签，甲持原物签。改槽、超量、旧版本应拒绝。比对背包、双方现金和入库，异常冻结查操作号，勿重复补款。
3. 乙开工两批后停，丙买 10 锭开工一批，甲农场开工。商业 → 工程，丁填企业号、×30、#1、预算 40，丙报整包 1 台总价 25，甲报 30 麦总价 12。丁选两包，试改价超支，恢复后重选。三方各签，核对结算号、工资、销售成本、实际入库。丁安装所得设备开工。缺货时等补产，居民购买可能改变余量。
4. x 小于 -128 建西岭农场，x 大于等于 128 建两家东岸面包厂。累积至少 90 麦，报价 0.40。商业 → 运输，买方填企业号、#供应号、×数量、到岸限价 0.46。先直发 50，再直发 40 应拒绝，改 10 直达和 30 绕行，单独确认。检查三边占用 30、30、60，后两笔运费合计 2.10，分别 20 和 40 刻到货。在途重启，确认不可提前使用、不重复发货。
5. 查[领域样本](prototype-020.csv)，货币以分计，mill 和 project 连续，freight 为独立初始场景。CommercialTest 的四身份使用真实 SQLite 与 M1、模拟主手保存证据和标志。冶炼耗 20 粗铁、10 煤，产 20 锭，居民买 2，余 18。工程交付后再产面包 10。资金总额各观察点 1270000 分。货运行只列该笔采购和当时可用麦。保留 0.16 压力实验，短期成功不保证盈利。

## 可选扩展（待验）

- 按 [0.17](Prototype-017.md) 检查谈判、股票、分红和独占配方，核对持股环图、历史折线、工程柱图、线路选择、空值、中英、不同 GUI Scale 与滚动确认。
- 地下退出、卸载、重登不补矿，普通人不得封营地。管理员 /vep depths 查滞留（含离线），撤空后 /vep depths 世代号 才可轮换。检查死亡掉落、多人掉线与重启。[交割异常处理](../design/VE-Underground-Expedition-018.md)。
