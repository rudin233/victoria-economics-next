# INIT-08.1 YAWP 专项人工验收

本轮验证 Y01～Y09。INIT-08 五项最低人工验收沿用既有结论，Y10 随机械作业专项处理。本轮准备及编译已完成，游戏结果全部待人工。验收以 [INIT-08 原验收定义](INIT-08-acceptance.md)和[集成规范](../architecture/VE-Mod-Integration-Design-v1.0.md)为准，逐项填写[追踪表](INIT-08-YAWP-tracking.md)。

## 1. 已核对并准备的环境

| 项目 | 实际状态 |
|---|---|
| 原独立服务端 | `C:\Users\A103-2\VE-M1-Acceptance-Server`。启动参数及现有库为 NeoForge 21.1.268。PATH 中的 Java 为 21.0.12。 |
| 原 mods 与存档 | 原 `mods` 只有 VE 0.1.0，SHA-256 `ebffb2498c0ebca9c7f88ba75903199dca86b8ff29fb98d9e85eb40976bb8b94`，缺少三个 foundation 服务端模组。原 `level-name=m1-items-acceptance`。原 JAR、设置、世界、数据库及 sidecar 保持原状。 |
| 专项服务端 | `C:\Users\A103-2\VE-M1-Acceptance-Server\yawp-foundation`。通过目录联接复用现有 `libraries`，其余运行路径独立。采用 `level-name=init08-yawp-acceptance`、`127.0.0.1:25566`、在线认证与白名单。 |
| 专项客户端目录 | 同一父目录下的 `yawp-foundation-client`。已布置匹配的 VE 和 LDLib2；检查到 HMCL 配置指向默认游戏目录，相关目录内未查到可确认的 NeoForge 21.1.268 客户端配置。负责人需在现有启动器选用匹配的 Minecraft 1.21.1 / NeoForge 21.1.268 / Java 21 配置并指向该目录。 |
| 实际模组 | 服务端 YAWP 0.6.3-beta4、Forge Config API Port 21.1.6、LDLib2 2.2.48、VE 0.1.0 和独立 Y09 探针。客户端为 LDLib2 2.2.48 和 VE 0.1.0。锁定依赖复用本地缓存，经 `manage.py install --profile foundation` 校验 SHA-512。 |
| VE 发布 JAR | 工作区 `ve-neoforge/build/libs/victoria_economics-0.1.0.jar`，SHA-256 `9a35db92207753d2e52ff456fccb5613bb660dad1c8525818257f722ab6eae1c`，双端布置文件一致。 |
| Y09 探针 | `ve-neoforge/build/init08-yawp-probe/ve-init08-yawp-probe-0.1.0.jar`，已放入专项服务端的 `mods`，SHA-256 `894589c1c043c4f622a75c6b7331b80027832279ff0ecbf5742ce377c7e81537`。客户端无需安装探针。 |

## 2. 人工启动与身份

负责人在 PowerShell 中确认工作目录，查看 `server.properties` 的 `level-name`，再启动。EULA 由负责人按 Minecraft 启动提示处理。后续重启使用同一专项目录。

```powershell
Set-Location -LiteralPath 'C:\Users\A103-2\VE-M1-Acceptance-Server\yawp-foundation'
Get-Location
Select-String -LiteralPath server.properties -Pattern '^level-name='
.\run.bat nogui
```

在专项服务端控制台执行以下命令。替换 `AdminName`、`MemberName`、`VisitorName` 为三个真实上线账号。角色可依次登录，保留各自记录。远端参与时由负责人按实际隔离网络配置监听地址和访问范围。

```text
whitelist add AdminName
whitelist add MemberName
whitelist add VisitorName
op AdminName
```

OP 建立夹具和读证据，两位普通玩家保持非 OP。Member 和 Visitor 在测试点用生存模式和同类工具。Y05 临时授予 Visitor 区域 Owner 后撤销。截图应能区分 OP、区域 Owner、Member、陌生人。保存 `config` 下 YAWP 实际配置的相关设置，特别是管理命令限制、OP Flag 豁免、层级 Owner 及成员行为。采用实测值。默认地形下先确认坐标可安全站立、无其他保护或出生点保护。必要时仅在专项世界整理试验台。

各命令块需按条执行，夹有玩家动作或读回的步骤须停下来留证。玩家聊天栏使用前导 `/`，控制台省略。以下使用父区 `100 64 100` 至 `116 80 116` 和原验收上下层坐标。如原版坐标不可用或锁定版拒绝原父子边界，记录具体回执与实际采用的偏移或内缩坐标。

## 3. Y01～Y09

### Y01 创建、重复名与删除

```text
/yawp dim minecraft:overworld create local ve_init08_parent Cuboid 100 64 100 116 80 116
/yawp dim minecraft:overworld create local ve_init08_lower Cuboid 100 64 100 116 70 116 ve_init08_parent
/yawp dim minecraft:overworld create local ve_init08_upper Cuboid 100 71 100 116 80 116 ve_init08_parent
/yawp local minecraft:overworld ve_init08_lower add flag break-blocks Denied
/yawp local minecraft:overworld ve_init08_lower info
/yawp dim minecraft:overworld create local ve_init08_lower Cuboid 130 64 130 136 70 136
/yawp local minecraft:overworld ve_init08_lower area
/yawp local minecraft:overworld ve_init08_lower list flag
/yawp dim minecraft:overworld create local ve_init08_temp Cuboid 130 64 130 136 70 136
/yawp dim minecraft:overworld delete ve_init08_temp -y
/yawp local minecraft:overworld ve_init08_temp info
/yawp dim minecraft:overworld list local
```

保留创建、重复拒绝及删除回执，重复后原范围、层级及 Denied 保持。临时区查询应失败，列表仅剩各个有效测试区。客户端的管理回执和保护状态均需留证。

### Y02 坐标、边界与维度

```text
/execute in minecraft:overworld run ve_yawp_probe at 105 70 105
/execute in minecraft:overworld run ve_yawp_probe at 116 70 105
/execute in minecraft:overworld run ve_yawp_probe at 117 70 105
/execute in minecraft:the_nether run ve_yawp_probe at 105 70 105
/yawp local minecraft:overworld ve_init08_lower show local
/yawp local minecraft:overworld ve_init08_lower hide local
/setblock 105 70 105 minecraft:stone
/setblock 116 70 105 minecraft:stone
/setblock 117 70 105 minecraft:stone
```

记录三点的候选区与负责区、外侧差一方块及异维度同 XYZ。用 Visitor 在主世界相同测试块上验证实际破坏，边界内外各一处。异维度回读若显示 `dimension data unavailable`，先由负责人让对应维度正常加载后复查，缺失状态不得记为空集合。需要验证异维度实际动作时，在隔离世界经 OP 确认安全平台后，以同坐标同测试块作对照，并先记录该维度的已有保护。保存 F3 坐标、可视化、动作结果和探针查询。判据为主世界区域保护按实际范围及所属维度生效。

### Y03 层级、重叠、优先级与继承

```text
/yawp local minecraft:overworld ve_init08_parent list children
/yawp local minecraft:overworld ve_init08_parent add flag break-blocks Denied
/yawp local minecraft:overworld ve_init08_upper add flag break-blocks Allowed
/execute in minecraft:overworld run ve_yawp_probe at 105 71 105
/yawp flag local minecraft:overworld ve_init08_upper break-blocks state Disabled
/yawp flag local minecraft:overworld ve_init08_upper break-blocks state Allowed
/yawp dim minecraft:overworld create local ve_init08_overlap Cuboid 114 65 104 120 69 110
```

每次切换后，OP 用 `/setblock 105 71 105 minecraft:stone` 恢复试块，Visitor 以同一身份破坏并重复一次。登记父子关系、优先级、override 实际值及有无继承。若部分重叠的根层区域创建成功，执行下组命令，用 `/setblock 115 67 106 minecraft:stone` 布置同一点的试块并复验。若拒绝，保留回执和区域列表。查询返回的负责区是 API 观测值，以实际游戏行为确认保护判定。

```text
/yawp local minecraft:overworld ve_init08_overlap add flag break-blocks Allowed
/yawp local minecraft:overworld ve_init08_overlap state priority 10
/execute in minecraft:overworld run ve_yawp_probe at 115 67 106
/yawp local minecraft:overworld ve_init08_overlap state priority -10
/execute in minecraft:overworld run ve_yawp_probe at 115 67 106
/yawp dim minecraft:overworld delete ve_init08_overlap -y
```

### Y04 Flag 三态

```text
/yawp dim minecraft:overworld create local ve_init08_y04 Cuboid 130 64 130 136 70 136
/yawp local minecraft:overworld ve_init08_y04 add flag break-blocks
/yawp flag local minecraft:overworld ve_init08_y04 break-blocks state Denied
/yawp local minecraft:overworld ve_init08_y04 list flag
/yawp flag local minecraft:overworld ve_init08_y04 break-blocks state Allowed
/yawp local minecraft:overworld ve_init08_y04 list flag
/yawp flag local minecraft:overworld ve_init08_y04 break-blocks state Disabled
/yawp local minecraft:overworld ve_init08_y04 list flag
```

每个状态后读回再用 Visitor 破坏 `132 67 132` 的同类测试块。每轮由 OP 恢复同一方块，例如 `/setblock 132 67 132 minecraft:stone`，并测区域外同种控制块。Denied 应拒绝；在无其他适用保护的对照下 Allowed 应允许，Disabled 交由其余适用保护，结合 Y03 的继承结果解释。每轮保存状态、实际动作、方块及掉落前后情况。

### Y05 角色隔离

```text
/yawp local minecraft:overworld ve_init08_lower add player member MemberName
/yawp local minecraft:overworld ve_init08_lower list member player
/yawp local minecraft:overworld ve_init08_lower list owner player
/yawp local minecraft:overworld ve_init08_lower add player owner VisitorName
/yawp local minecraft:overworld ve_init08_lower list owner player
/yawp local minecraft:overworld ve_init08_lower remove player owner VisitorName
/yawp local minecraft:overworld ve_init08_lower list owner player
```

先测 Visitor（陌生人）和 Member，再临时授予 Visitor 区域 Owner 测一次并撤销，最后测 OP（全局管理员）。所有人以同样游戏模式和工具尝试破坏同一点，由 OP 逐轮恢复原块。陌生人不得绕过 Denied。记录各身份的实际授权、操作是否成功、消息及物品数量，核对撤销后 Visitor 恢复陌生人结果。Owner/Member 的实测能力保持在 YAWP 权限语义内。

### Y06 垂直隔离

```text
/yawp flag local minecraft:overworld ve_init08_lower break-blocks state Denied
/yawp flag local minecraft:overworld ve_init08_upper break-blocks state Allowed
/execute in minecraft:overworld run ve_yawp_probe at 105 70 105
/execute in minecraft:overworld run ve_yawp_probe at 105 71 105
/execute in minecraft:overworld run ve_yawp_probe at 117 70 105
/setblock 105 70 105 minecraft:stone
/setblock 105 71 105 minecraft:stone
/setblock 117 70 105 minecraft:stone
```

Visitor 测三个块。核对相同 XZ 的两层各自命中、下层拒绝、上层在无父级覆盖时允许、箱外与世界基线一致。若上层也拒绝，核对 Y03 的继承与覆盖并保留证据，先确认是否能在原规则下通过明确的非覆盖父级配置或移除测试专用父 Flag 得到两层独立结论。此操作只用于本次新世界的样本区域，任何调整必须记下前后 Flag。保存各点 F3、回执、前后方块和掉落。

### Y07 管理、破坏、容器、交互及通行

```text
/yawp local minecraft:overworld ve_init08_lower add flag access-container Denied
/yawp local minecraft:overworld ve_init08_lower add flag use-blocks Denied
/setblock 106 69 105 minecraft:chest
/item replace block 106 69 105 container.0 with minecraft:diamond 3
/setblock 107 68 105 minecraft:stone
/setblock 107 69 105 minecraft:lever[face=floor]
/data get block 106 69 105 Items
/clear MemberName minecraft:diamond 0
/clear VisitorName minecraft:diamond 0
```

Member 在自己的聊天栏执行下两条。必须被拒绝，OP 用 `list owner player` 和 `list flag` 确认两项保持不变。

```text
/yawp local minecraft:overworld ve_init08_lower add player owner VisitorName
/yawp flag local minecraft:overworld ve_init08_lower break-blocks state Allowed
```

Member 与 Visitor 各自从区域外走入，尝试破坏下层目标、开箱拿走一颗钻石、拨动拉杆。记录通行、破坏、开箱、取物、交互各自回执。用 `/data get block 106 69 105 Items`、`/clear MemberName minecraft:diamond 0` 和对应 Visitor 命令复核箱及背包计数。拨杆状态可用 `/execute if block 107 69 105 minecraft:lever[powered=false] run say Y07-lever-off` 回读。每位测试者开始前由 OP 恢复同一夹具。未经授权的行为应无方块、容器、背包和交互副作用。成员角色的资源行为按实际默认策略记录；如其权限宽于未来租户需要，记为 B 的权限证据缺口，保持真实交付关闭。

### Y08 同世界正常重启

重启前后执行同一组命令。控制台 `stop` 后退出，再从专项工作目录执行 `.\run.bat nogui`，核对实际世界名。

```text
/yawp local minecraft:overworld ve_init08_lower area
/yawp local minecraft:overworld ve_init08_lower list member player
/yawp local minecraft:overworld ve_init08_lower list flag
/execute in minecraft:overworld run ve_yawp_probe at 105 70 105
```

预期区域身份与坐标、Member、三种 Flag 的实际状态保持。重启后 Visitor 复查 Denied 行为，保留前后截图、正常停机与启动日志。这里只验证 YAWP 状态恢复。

### Y09 外部管理变更、事件和独立读回

启动后在 `logs/latest.log` 确认 `[VE-YAWP-PROBE] listeners registered`，执行一次 `/ve_yawp_probe at 105 70 105` 核对只读命令。探针以 NeoForge 游戏事件总线最低优先级观察七类事件并记录事件名、区域、维度、执行者、线程、服务端线程判定及当时取消状态。探针不改变事件、区域或权限。由 OP 直接运行下面的 YAWP 命令，每个动作与后续读回单独保留时间。额外采用控制台对临时区执行一次测试修改，可对照非玩家来源。

```text
/yawp dim minecraft:overworld create local ve_init08_y09 Cuboid 140 64 140 146 70 146
/yawp local minecraft:overworld ve_init08_y09 info
/yawp local minecraft:overworld ve_init08_y09 area set Cuboid 140 64 140 147 70 146
/yawp local minecraft:overworld ve_init08_y09 area
/yawp local minecraft:overworld ve_init08_y09 rename ve_init08_y09_new
/yawp local minecraft:overworld ve_init08_y09_new info
/yawp local minecraft:overworld ve_init08_y09_new add flag break-blocks
/yawp flag local minecraft:overworld ve_init08_y09_new break-blocks msg set Y09-test-message
/yawp flag local minecraft:overworld ve_init08_y09_new break-blocks state Allowed
/yawp local minecraft:overworld ve_init08_y09_new list flag
/yawp local minecraft:overworld ve_init08_y09_new add player member MemberName
/yawp local minecraft:overworld ve_init08_y09_new list member player
/yawp local minecraft:overworld ve_init08_y09_new remove flag break-blocks
/yawp local minecraft:overworld ve_init08_y09_new list flag
/yawp dim minecraft:overworld delete ve_init08_y09_new -y
/yawp dim minecraft:overworld list local
```

| 动作 | 待对照日志 | 独立结果证据 |
|---|---|---|
| 创建、范围更新、重命名、删除 | `Region.Create`、`Region.UpdateArea`、`Region.Rename`、`Region.Remove` | 查询区域是否存在、范围端点、重命名前后 ID 名称及删除后列表 |
| 添加、消息修改、移除 Flag | `Flag.Add`、`Flag.UpdateFlagMessage`、`Flag.Remove` | Flag 列表与状态，消息修改后可用实际拒绝触发作对照 |
| Flag 状态修改、成员添加 | 检查日志有无对应回调，单独标为覆盖或缺口 | Flag 状态和成员列表前后，对照实际保护 |
| 重复创建或其他被拒绝命令 | 记录是否发出事件、线程及取消状态 | 读回确认实际范围、Flag 或成员是否改变 |

证据分三级。**静态** 已从 SHA-512 匹配的 JAR 用 `javap` 确认签名、`NeoForgeRegionEventDispatcher` / `NeoForgeFlagEventDispatcher` 向 `NeoForge.EVENT_BUS.post` 的调用，以及 `FlagCommands` 中状态命令直接调用 `IFlag.setState` 的路径，该路径没有发布 Flag 变更事件。**编译** 独立探针已通过，读取使用 `RegionManager.getDimRegionApi` 和位置查询。**运行** 待记录实际回调和读回，包括成功但未产生事件的管理入口。事件可能在操作生效前触发，日志表明该监听点收到事件。只有受控读回与实际效果才表明修改生效。读回能辅助人工发现偏差，生产侧覆盖性、权限交付、跨资源原子性和恢复仍需另行验证。

## 4. 证据、复建与清理

保留每项命令回执、账号角色、维度及坐标、前后截图、箱/背包计数、`logs/latest.log` 与必要的 `logs/debug.log`。正常停机后分别保存各轮日志，避免重启覆盖。Y09 可用 `Select-String -LiteralPath logs/latest.log -Pattern 'VE-YAWP-PROBE'` 提取事件。提交报告时可脱敏账号和网络信息，保持同一身份可关联。

探针已安装。若需从仓库重新编译，使用以下命令。旧的通用 INIT-08 探针用于其他专项，当前 foundation 实例只需 YAWP 探针。替换探针前先停机并保存旧文件，核对新文件散列。

```powershell
.\gradlew.bat :ve-neoforge:init08YawpProbeJar '-PveYawpProbeMods=.gradle/init08-staging-f2efab97/foundation-server/mods' --console=plain
Get-FileHash -Algorithm SHA256 -LiteralPath 've-neoforge/build/init08-yawp-probe/ve-init08-yawp-probe-0.1.0.jar'
```

准备阶段已执行上面的探针构建、`.\gradlew.bat build --no-build-cache --console=plain` 及 `.\gradlew.bat :ve-neoforge:test --rerun --no-build-cache --console=plain`，均通过。NeoForge JVM 测试 23 项通过，失败、错误及跳过为 0。发布包散列保持为本指南列出的 M2.1-A 散列，发布包无探针成员，探针 JAR 无内嵌 YAWP。原服务端 JAR 与世界设置复查一致。

失败时保持现场和权限规则，记录命令、精确回执和探针日志。评估偏差前暂停后续依赖该能力的测试。若实际操作产生了未预期的授权或修改，停止专项服并保留日志、配置及测试世界，针对该场景核实后再恢复。验收结束先归档证据。如还需复用本测试世界，仅清理本轮精确命名的样本区域，依次删子区 `ve_init08_upper`、`ve_init08_lower`，再删父区 `ve_init08_parent`，并清理仍存在的 `ve_init08_y04` 及临时测试区。使用 `/yawp dim minecraft:overworld delete <区域名> -y`，逐个查询。正常停机后可把独立探针 JAR 移到专项目录下的证据文件夹。保留所有测试存档，也保留指向原安装库的 `libraries` 联接及其目标内容。

[YAWP 区域语法](https://z0rdak.github.io/yawp-docs/docs/commands/region/overview) · [维度管理](https://z0rdak.github.io/yawp-docs/docs/commands/region/dimension-commands) · [局部区域](https://z0rdak.github.io/yawp-docs/docs/commands/region/local-commands) · [Flag 管理](https://z0rdak.github.io/yawp-docs/docs/commands/flag/flag-commands) · [YAWP Java API](https://z0rdak.github.io/yawp-docs/docs/advanced/java-api)
