# Victoria Economics 整合包

## F0 独立 finance 配置

金融版默认开发目标为 `finance`。`list`、`fetch` 和 `install` 省略 `--profile` 时均使用它，显式选项优先。客户端只安装 LDLib2 2.2.48，服务端另装 YAWP 0.6.3-beta4、Forge Config API Port 21.1.6 和 squaremap 1.3.2。VE 发布 JAR 单独传入。使用新实例，保留历史世界。负责人批准延期人工联合验收，正式运营仍须补验通过并获确认。[分端安装与验收](../docs/testing/F0-finance-acceptance.md)

finance 复用稳定锁的 foundation 和 stable 阶段，跳过 industry。LDLib2 的 JEI 客户端依赖可选，squaremap 自带 Cloud。正式联合验收不安装探针或演示数据包。历史探针单独编译仍需 JEI API 缓存。载具和 OpenMap 实验暂停。

## 本地测试服务端

本地开发、原型试玩和人工验收统一使用以下 `server.properties` 默认值。新建、重新部署和更新实例都要保留这两项，不得自动恢复在线认证。正式对外运营服独立配置，不适用此规则，不要放在本地测试目录。

```properties
online-mode=false
enforce-secure-profile=false
```

- `manage.py install --side server` 在 `modpack/run/` 下自动应用这两项。客户端和该目录之外的实例不会由安装命令改写认证配置。新文件使用[本机模板](config/local-server/server.properties)，仅绑定 `127.0.0.1`。已有文件保留其他键，包括监听地址、世界名、端口和白名单。
- Gradle 的 `:ve-neoforge:runServer` 在 `ve-neoforge/run/` 缺少配置时创建同一模板。已有值不符时会在启动前停止。可单独运行 `.\gradlew.bat :ve-neoforge:prepareLocalServer` 核对，不启动游戏。
- 手动布置、外部目录的本地测试实例或仅更新 JAR 时，确认已停服，在仓库根执行下列命令。把路径换成本次**本地测试**目录。复核两个开关均为 `false`，建议仅监听本机。已有文件中空的 `server-ip` 会监听所有接口，勿将离线服暴露到不受信网络。

```powershell
$instance = 've-neoforge/run'
python modpack/manage.py local-server --instance $instance
if ($LASTEXITCODE) { throw 'Local server configuration failed' }
Select-String -LiteralPath (Join-Path $instance 'server.properties') -Pattern '^(online-mode|enforce-secure-profile|server-ip|white-list)='
```

离线模式不校验账号所有权。同名玩家的离线 UUID 可能与在线 UUID 不同，白名单不能证明身份。请用隔离世界，勿沿用线上账本或自动迁移权限。只有[原型](../docs/testing/Prototype-0.1.md)的专用入口支持本机离线试玩。M1 在线身份及物品交割专项仍需单独验证。

## INIT-08 历史锁与复现

使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.268 和 Python 3.11 或更新版本。下表的客户端与服务端均指物理端。锁定清单逐文件记录原始下载、SHA-512、NeoForge 元数据中的依赖范围和嵌套坐标。发行 JAR 由各实例从官方 CDN 下载，也可共用已校验的本地缓存。

| 模组 · JAR 内版本 | 稳定包安装端 | 许可证 | 锁定发布 |
|---|---|---|---|
| YAWP 0.6.3-beta4 | 服务端 | AGPL-3.0-only | [发行文件](https://modrinth.com/mod/yawp/version/HngBli00) |
| Forge Config API Port 21.1.6 | 服务端 | MPL-2.0 | [发行文件](https://modrinth.com/mod/forge-config-api-port/version/tWlsPKJI) |
| LDLib2 2.2.48 | 双端 | LGPL-3.0-only | [发行文件](https://modrinth.com/mod/ldlib/version/3BaeQvDB) |
| Create 6.0.10 | 双端 | Create Mod License | [发行文件](https://modrinth.com/mod/create/version/UjX6dr61) |
| Farmer's Delight 1.3.4 | 双端 | MIT | [发行文件](https://modrinth.com/mod/farmers-delight/version/XTVZDOol) |
| JEI 19.76.1.484 | 客户端 | MIT | [发行文件](https://modrinth.com/mod/jei/version/Eynzc0hl) |
| MezzConfig 0.7.3 | 客户端 | MIT | [发行文件](https://modrinth.com/mod/mezzconfig/version/20M07wi0) |
| squaremap 1.3.2 | 服务端 | MIT，含 BSD-2-Clause 的 Leaflet | [发行文件](https://modrinth.com/mod/squaremap/version/z5esjXfR) |

| 实验模组 · JAR 内版本 | 实验配置 | 许可证 | 锁定发布 |
|---|---|---|---|
| Sable 2.0.6 | `vehicles` 双端 | PolyForm Shield License | [发行文件](https://modrinth.com/mod/sable/version/fg9dTRz9) |
| Create: Aeronautics 1.3.3 | `vehicles` 双端 | Simulated Project License | [发行文件](https://modrinth.com/mod/create-aeronautics/version/demX2roU) |
| OpenMap 0.0.2 | `openmap` 双端 | MIT | [发行文件](https://modrinth.com/mod/open-map/version/KLy483n5) |

实际两份锁为 [stable.json](manifests/stable.json) 和 [experiments.json](manifests/experiments.json)。YAWP 要求 Forge Config API Port，JEI 要求 MezzConfig。Create 自带 Registrate、Flywheel 和 Ponder；LDLib2 自带 Taffy、Yoga 和 Kotlin；squaremap 自带 Cloud；Sable 自带 companion、Rapier 和 Veil，Aeronautics 的同一个 JAR 提供 aeronautics、offroad 和 simulated。其余递归嵌套项目和版本见清单。保持发行 JAR 原样安装，避免重复装入其中已打包的组件。部署不依赖手工文件加载顺序，NeoForge 根据 JAR 内元数据排序。

## 准备实例

先使用官方安装器为每个客户端、服务端准备单独实例。Windows 从仓库根运行以下命令。Linux 使用 `./gradlew`、`python3`，并定义相同的路径变量。

```powershell
.\gradlew.bat clean build
$ve = 've-neoforge/build/libs/victoria_economics-0.1.0.jar'
$cache = '.gradle/init08-cache'
python modpack/manage.py fetch --profile stable --side both --cache $cache
python modpack/manage.py install --profile stable --side server --cache $cache --instance modpack/run/stable-server --ve-jar $ve
python modpack/manage.py install --profile stable --side client --cache $cache --instance modpack/run/stable-client --ve-jar $ve
```

可用配置如下。每个配置使用独立的游戏目录和测试世界。

| 配置 | 内容 |
|---|---|
| `base` | 只安装本地 VE 发布 JAR，用于独立客户端/服务端与 SQLite 基线 |
| `foundation` | LDLib2，服务端额外安装 YAWP 与 Forge Config API Port |
| `finance` | `foundation` + 服务端 squaremap、回环监听配置 |
| `industry` | `foundation` + Create、Farmer's Delight，客户端额外安装 JEI 与 MezzConfig |
| `stable` | `industry` + 服务端 squaremap、回环监听配置 |
| `vehicles` | `industry` + Sable、Aeronautics |
| `openmap` | `industry` + OpenMap |

`list` 显示所选文件和散列，`fetch` 仅准备缓存，`install` 仅布置文件。从新实例安装，现有 JAR、squaremap 配置的内容不同或发现额外 JAR 时会停止。squaremap 首次运行后可能写入默认设置；重建验收实例时保留原目录作为证据并使用新目录。实验实例始终使用单独目录，地图初始设置仅允许服务器本机访问。

## 构建独立验收探针

```powershell
.\gradlew.bat :ve-neoforge:init08ProbeJar '-PveProbeMods=.gradle/init08-cache'
$probe = 've-neoforge/build/init08-probe/ve-init08-probe-0.1.0.jar'
python modpack/manage.py install --profile stable --side server --cache $cache --instance modpack/run/stable-probe-server --ve-jar $ve --probe-jar $probe
python modpack/manage.py install --profile stable --side client --cache $cache --instance modpack/run/stable-probe-client --ve-jar $ve --probe-jar $probe
```

两端均需安装同一探针 JAR。测试 LDLib2 和缺席的 JEI/squaremap 时将上述配置换成 `foundation`。需要载具与 OpenMap 时分别替换为 `vehicles`、`openmap`，各使用自己的目录。数据包由负责人选用并放进一次性世界的 `datapacks/`。操作、预期、日志及清理步骤见[验收指南](../docs/testing/INIT-08-acceptance.md)。
