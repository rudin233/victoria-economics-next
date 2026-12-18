# F0-C · finance 独立人工联合验收

**未执行，负责人批准延期。** [F0 已关闭](F0-closeout.md)。本清单供后续补验。 Windows PowerShell，仓库根目录，Java 21、Python 3.11+、Minecraft 1.21.1、NeoForge 21.1.268。finance 是默认开发目标，正式运营前需补验通过并由负责人确认。保留原实例和世界。使用新目录，实体转换默认关闭。本地验收服新建、重部署和更新均按[部署说明](../../modpack/README.md#本地测试服务端)保留 `online-mode=false` 和 `enforce-secure-profile=false`，不得自动恢复在线认证。正式对外运营服另行配置。不要添加 M1.5 启用参数、历史测试数据包或探针。

## 1. 选择已准备的目录或重新布置

本机 F0-C 已在以下两个目录布置模组和服务端地图配置。服务端运行库与客户端启动器由负责人按 §2 准备。每次开启新 PowerShell 窗口先在根目录执行本段。

```powershell
$repo = (Get-Location).Path
$serverDir = Join-Path $repo 'modpack/run/finance-server'
$clientDir = Join-Path $repo 'modpack/run/finance-client'
$installer = Join-Path $env:USERPROFILE 'Downloads/neoforge-21.1.268-installer.jar'
java -version
python --version
python modpack/manage.py list --profile finance --side server
python modpack/manage.py list --profile finance --side client
```

**已准备的目录直接跳到文件核对。** 如在其他机器上重建，或需要重新测试，在仓库根另开一对全新目录，保留变量供后续使用。下列构建不执行 clean，以保留本地测试快照。

```powershell
$batchId = [guid]::NewGuid().ToString('N')
$serverDir = Join-Path $repo "modpack/run/finance-server-$batchId"
$clientDir = Join-Path $repo "modpack/run/finance-client-$batchId"
$packCache = Join-Path $repo '.gradle/finance-cache'
.\gradlew.bat build
if ($LASTEXITCODE) { throw 'Build failed' }
$veJar = Join-Path $repo 've-neoforge/build/libs/victoria_economics-0.1.0.jar'
python modpack/manage.py fetch --profile finance --side both --cache $packCache
if ($LASTEXITCODE) { throw 'Fetch failed' }
python modpack/manage.py install --profile finance --side server --cache $packCache --instance $serverDir --ve-jar $veJar
if ($LASTEXITCODE) { throw 'Server staging failed' }
python modpack/manage.py install --profile finance --side client --cache $packCache --instance $clientDir --ve-jar $veJar
if ($LASTEXITCODE) { throw 'Client staging failed' }
```

**文件核对**　两端的 VE 发布 JAR 应同散列。对照 list 的 SHA-512 核对第三方文件。路径和日志记录在验收单。

```powershell
$serverDir
$clientDir
Get-ChildItem "$serverDir/mods/*.jar","$clientDir/mods/*.jar" | Get-FileHash -Algorithm SHA512 | Format-List
Get-Content -LiteralPath "$serverDir/squaremap/config.yml"
```

| 物理端 | 顶层 JAR 总数 | 除 VE 0.1.0 外的清单 |
|---|---|---|
| 客户端 | 2 | LDLib2 2.2.48 |
| 服务端 | 5 | LDLib2 2.2.48、YAWP 0.6.3-beta4、Forge Config API Port 21.1.6、squaremap 1.3.2 |

嵌套库随原 JAR 加载。两端均无 Create、Farmer's Delight、JEI、MezzConfig、Sable、Aeronautics、OpenMap。发现多余 JAR 或已有存档时另选新实例。

## 2. 独立服务端与客户端

1. 使用官方 NeoForge 21.1.268 安装器。下列命令只在新服务端目录安装一次。确认实例未运行，25565 和本机 8080 可用。

```powershell
if (Test-Path "$serverDir/run.bat") { throw 'Server already installed' }
Push-Location -LiteralPath $serverDir
try {
    java -jar $installer --installServer
    if ($LASTEXITCODE) { throw 'NeoForge installation failed' }
} finally { Pop-Location }
```

2. 在根目录执行以下启动块，首次如停在 EULA，请阅读并在同意后自行设置该目录的 `eula.txt`，再次执行启动块。默认 `level-name=world`。不向已有世界注入文件。

```powershell
python modpack/manage.py local-server --instance $serverDir
if ($LASTEXITCODE) { throw 'Local server configuration failed' }
Push-Location -LiteralPath $serverDir
try { .\run.bat nogui } finally { Pop-Location }
```

3. 等待 `Victoria Economics database ready at`、`Victoria Economics clock ready` 与 `Done`。记录 WAL、FULL、账本路径及启动时钟快照。确认加载四个服务端模组和 VE，无缺少必需依赖、客户端类误加载或账本隔离错误。
4. 用官方安装器的 Install client 安装相同 NeoForge 版本。在启动器新建该版本配置，游戏目录指定为上面输出的 `$clientDir` 实际路径，使用 Java 21。手动启动，在模组列表确认 VE 与 LDLib2 版本，进入多人游戏直连 `127.0.0.1:25565`。第二位玩家可用同一台机器上独立配置的客户端和不同测试名连接。
5. 验证两端完成握手、进入世界、断开及重连，无 JEI 等缺席模组导致的类加载或注册错误。LDLib2 本项检查加载和联机。独立探针 UI 与合成地图图层按 [INIT-08](INIT-08-acceptance.md) 另验，发布包没有 `/ve_init08` 命令。Gradle 开发运行目录不作为本次发行包证据。

## 3. 兼容、账户与时间

| 检查项 | 操作与预期 | 结果 |
|---|---|---|
| 加载与联机 | 按 §2 记录加载清单和两端日志，确认移出模组缺席时 VE 正常工作 | 未执行，批准延期 |
| YAWP | OP 按下面命令建立空白测试区，普通非成员在区域内破坏测试方块应被拒，在区域外同类方块可正常操作。重启后复查 | 未执行，批准延期 |
| squaremap | 服务端本机浏览器打开 `http://127.0.0.1:8080`，在地图生成后检查页面与主世界图块，确认只监听回环、无玩家追踪 | 未执行，批准延期 |
| 身份、余额与库存 | 新玩家开户、重放、查询和越权拒绝。核对实体转换默认关闭 | 未执行，批准延期 |
| SQLite 和时钟 | 按下文检查有效推进、无玩家、停机边界与同存档重启 | 未执行，批准延期 |
| 双人基础交易 | 按 §4 用独立夹具核对预留、拒绝、交割和幂等 | 未执行，批准延期 |

YAWP 示例需选择远离出生保护和其他区域的可破坏位置，按地面高度调整两端坐标。测试区域名必须全新，使用 OP 账号执行，按锁定版本命令补全核对 Flag。

```text
/yawp dim minecraft:overworld create local ve_finance_test Cuboid 100 64 100 116 80 116
/yawp local minecraft:overworld ve_finance_test add flag break-blocks Denied
/yawp local minecraft:overworld ve_finance_test info
```

**认证专项边界**　本地离线服可检查加载、联机、保护、地图、SQLite 和时钟。执行下列 `/ve_economy` 命令应拒绝未认证会话。正向开户、余额与库存复查和 §4 成交仅适用于另行安排的认证专项，不能用离线结果代替，禁止自动切换本地服认证模式。

在认证专项环境中，在 PowerShell 用 `[guid]::NewGuid()` 生成每笔请求的 UUID。游戏聊天中将尖括号连同内容替换为实际值。开户使用同一个请求重复两次，返回同一 Actor 和账户。后续使用 Actor UUID，记录余额与库存均为零。查询别人的主体须拒绝。普通玩家不能执行 `/ve_items deposit` 或 `withdraw`，管理员只读查询不代表转换开启。

```text
/ve_economy open <请求UUID>
/ve_economy balance <本人Actor>
/ve_economy stock <本人Actor> ve:iron_ingot
/ve_economy offers <本人Actor> 10 0
```

服务端控制台执行 `ve_time_status`，间隔约 10 秒再查。正常 1 倍速下每有效秒约一经济刻，记录 C/T/B。全员退出后复查，再执行 `time set day` 并复查，经济时间不随昼夜跳变。用 `stop` 正常停服。记录 `clock stopped` 与 `database closed`，保留两端 `logs/latest.log`。停机约 60 秒后重复 §2 启动块，比较停止和启动快照，允许消化已受理 T，停机时长不增加预算。重新登录并复查保护与地图。主体、账户及库存留给认证专项复查。运行期间可用另一窗口检查监听和数据库文件。

```powershell
Get-NetTCPConnection -LocalPort 8080 -State Listen
Get-Item -LiteralPath "$serverDir/world/victoria_economics/ve-economy.sqlite"
Select-String -Path "$serverDir/logs/latest.log" -Pattern 'Victoria Economics|Done|yawp|squaremap|ldlib2|ERROR'
```

## 4. 双人交易 · 独立新世界（仅认证专项）

默认空账本缺少正向成交资产。沿用 [M1 人工验收](M1-acceptance.md) 的测试源集夹具。先正常停止 §2 服务端，保留 `world`。用两名不同玩家的真实认证 UUID 生成全新快照。仅复制工具输出的已验证 `ve-economy.sqlite`，不得选用 `fixture-source.sqlite`。下段从仓库根执行，给本次验收新建独立世界，用 `--world` 临时指定，保留原启动配置。

```powershell
$sellerPlayer = Read-Host 'Seller player UUID'
$buyerPlayer = Read-Host 'Buyer player UUID'
.\gradlew.bat :ve-persistence:prepareM1Acceptance "-PveAcceptanceSeller=$sellerPlayer" "-PveAcceptanceBuyer=$buyerPlayer"
if ($LASTEXITCODE) { throw 'Fixture creation failed' }
$snapshotPath = Read-Host 'Verified snapshot absolute path without quotes'
if ((Split-Path -Leaf $snapshotPath) -ne 've-economy.sqlite') { throw 'Wrong snapshot' }
$tradeWorld = 'finance-trade-' + [guid]::NewGuid().ToString('N')
$tradePath = Join-Path $serverDir $tradeWorld
if (Test-Path -LiteralPath $tradePath) { throw 'World already exists' }
$ledgerDir = New-Item -ItemType Directory -Path "$tradePath/victoria_economics"
[IO.File]::Copy($snapshotPath, (Join-Path $ledgerDir.FullName 've-economy.sqlite'), $false)
$tradeWorld
Push-Location -LiteralPath $serverDir
try { .\run.bat --world $tradeWorld nogui } finally { Pop-Location }
```

核对启动日志中的账本路径包含本次 `$tradeWorld`。若不一致，停止并检查启动参数。A、B 用工具输出的 Seller Actor、Buyer Actor，分别查询本人余额与库存。以下数量仅为 M1 隔离测试数据。

| 操作 | 预期 |
|---|---|
| 初始查询 | A 有经济铁锭 20、余额 0，B 余额 500.00、铁锭 0，预留为 0 |
| A 执行 `/ve_economy offer <A> <B> ve:iron_ingot 10 200.00 <请求1>` | OPEN，记录提议 UUID。A 预留 10，可用 10 |
| 双方各执行 `/ve_economy offers <本人Actor> 10 0` | 可见同一提议 |
| A 执行 `/ve_economy accept <A> <提议UUID> <请求2>` | 拒绝，提议和预留保持 |
| B 执行 `/ve_economy accept <B> <提议UUID> <请求3>` 后原样重放 | 返回同一 Settlement UUID。A、B 各有 10 铁锭，余额分别为 20000、30000 最小单位，预留清零 |

正常停服并用同一 `$tradeWorld` 重复最后的启动块，复查成交结果。实体转换、真实出库及其联合场景按 M1.5 原授权独立处理。记录日期、操作人、版本、实例路径、JAR 散列、脱敏日志、实际与预期差异。任一项失败或未执行均保留原状态。由负责人确认联合结果与运营范围。延期不阻塞 F1-P0 离线研究。
