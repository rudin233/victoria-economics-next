# INIT-08 兼容性验收

基线为 `2dcf87ae68e0b7071f3a9baab591c0e236143c60`。[INIT-06 云端构建](https://github.com/rudin233/victoria-economics-next/actions/runs/48479833836)和[INIT-07 Windows/Linux 云端构建](https://github.com/rudin233/victoria-economics-next/actions/runs/48484611897)已通过。负责人确认独立 NeoForge 服务端加载发布 JAR、SQLite 初始化及正常关闭与同世界重启保留、稳定包双端启动联机和主体模组基础功能。证据为负责人确认。INIT-04、INIT-07 的延期人工事项关闭。下表操作保留供专项回归。

精确版本和物理端见[整合包](../../modpack/README.md)，发行文件、源码入口、SHA-512、许可和递归依赖见[稳定锁](../../modpack/manifests/stable.json)及[实验锁](../../modpack/manifests/experiments.json)。表内场景均使用这些锁定版本。

## 源码与发行文件核查

| 模组 | 结论与影响 | 依据 |
|---|---|---|
| YAWP | 区域 API 包括维度与坐标查询，发行 JAR 有 Create、Remove、UpdateArea、Rename、PlayerEnter/Leave 以及 Flag 添加、删除事件。区域 Owner/Member 由 YAWP 管理，未来经济产权仍由 VE 管理。事件不能证明 Create 每条路径都经过保护。发行 JAR 声明 Forge Config API Port ≥21.1.3，NeoForge 最低为 21.1.228。 | [Java API](https://z0rdak.github.io/yawp-docs/docs/advanced/java-api) · [发布](https://modrinth.com/mod/yawp/version/HngBli00) |
| LDLib2 | `PlayerUIMenuType`、`SyncValue` 与 `RPCEvent` 可表达服务端校验、单向计数同步和网络回执。发行 JAR 有 `GraphView`、节点图工具及 GUI 绘制入口。时间序列图表仍需自定义控件可行性验证。探针使用独立 JAR，处理的都是内存测试数据。 | [1.21 源码](https://github.com/Low-Drag-MC/LDLib2/tree/1.21) · [发布](https://modrinth.com/mod/ldlib/version/3BaeQvDB) |
| Create | 6.0.10 的 `HarvesterMovementBehaviour` 查 `create:non_harvestable` 并通过 `BlockHelper.destroyBlockAs` 执行。机械手涉及 `DeployerFakePlayer` 和 `DeployerHandler`，移动钻头涉及 `DrillMovementBehaviour`。这些是分别测试主体、实际作用坐标及权限的入口。发行文件未确认跨各类设备的统一授权或效率 API。 | [1.21.1 源码](https://github.com/Creators-of-Create/Create/tree/mc1.21.1/dev) · [开发依赖](https://wiki.createmod.net/developers/depend-on-create/neoforge-1.21.1) |
| Farmer's Delight | 1.3.4 的原版砧板配方使用 `result` 及 `tool`，包含 `knife_dig` 和刀具标签。对应 NeoForge 下限 21.1.219。验收仅在隔离数据包替换野卷心菜产出。 | [砧板配方文档](https://github.com/vectorwing/FarmersDelight/wiki/Cutting-Board-Recipes) · [发布](https://modrinth.com/mod/farmers-delight/version/XTVZDOol) |
| JEI | `@JeiPlugin`、`IRecipeCategory` 和 `IRecipeRegistration` 可注册独立展示。发行 JAR 要求 MezzConfig；其 Minecraft 范围 `[1.21,1.21.1)` 通过 FML 4.0.45 的 `VersionSupportMatrix` 兼容映射满足，实际 1.21.1 匹配备选 1.21。该结论限于当前基线。 | [源码](https://github.com/mezz/JustEnoughItems) · [JEI 发布](https://modrinth.com/mod/jei/version/Eynzc0hl) · [FML 源码](https://github.com/neoforged/FancyModLoader) |
| Sable / Aeronautics | Sable 有 sub-level 辅助类和容器就绪事件。Aeronautics 发行文件要求 Sable 2.x、Create ≥6.0.10、NeoForge ≥21.1.247，并提供 aeronautics、offroad、simulated。依赖闭包成立。当前没有足以认定旋转后实际作用点、无驾驶员及伪玩家权限可靠的证据。 | [Sable 源码](https://github.com/ryanhcode/sable) · [Aeronautics 源码入口](https://github.com/Creators-of-Aeronautics/Simulated-Project) · [锁定发行](https://modrinth.com/mod/create-aeronautics/version/demX2roU) |
| squaremap | `SquaremapProvider`、`getWorldIfEnabled`、`SimpleLayerProvider` 及 marker API 支持按世界绘制圆、面、线。JAR 读取 `squaremap/config.yml`；默认 Web 监听所有地址，VE 验收配置改为回环并关闭默认的玩家追踪。Web 投影不得包含敏感信息。 | [源码](https://github.com/jpenilla/squaremap) · [发布](https://modrinth.com/mod/squaremap/version/z5esjXfR) |
| OpenMap | 0.0.2 提供客户端 `OpenmapApi.addLayer(LayerProvider)`，`OpenmapServerApi` 未提供相应权限图层 API。JAR 的 waypoint 同步以服务端玩家 UUID 查列表，再定向发送给该玩家。这是个人路标路径，未证明任意 VE 图层可实现授权投影。实验仅使用两账号的合成路标。 | [源码](https://github.com/kubabin/OpenMap) · [发布](https://modrinth.com/mod/open-map/version/KLy483n5) |

源码结论按公开项目和锁定 JAR 的签名、字节码或资源交叉核对。没有逐仓库复刻发布构建，行为由以下人工场景取得证据。

## 停机准备与日志

1. 从[安装说明](../../modpack/README.md)构建 VE 发布 JAR、可选探针和各组独立目录。客户端在官方启动器安装 NeoForge 21.1.268，选 Java 21 并为每个配置指定独立游戏目录。服务端在目标实例目录执行 `java -jar <NeoForge 安装器绝对路径> --installServer`。安装器由 [NeoForge 官方 Maven](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-installer.jar) 提供。[官方客户端说明](https://docs.neoforged.net/user/docs/client/) · [官方服务端说明](https://docs.neoforged.net/user/docs/server/)
2. 通过 `manage.py install` 安装每组；先验 `base`，再验 `foundation`、`industry`、独立的 `vehicles`、`stable` 和独立的 `openmap`，最后用全新 `stable` 双端做联合验收。探针可用于指定实验，正式稳定联合验收还需用一个没有探针和实验数据包的实例。分别配置 `level-name`，各组使用新世界。需要第二个账号时在同一套隔离网络内使用正常登录。
3. 负责人手动从实例目录运行 Windows `.\run.bat nogui` 或 Linux `./run.sh nogui`，并自行处理 Minecraft EULA。开发运行可另用共享 IDEA 配置 VE Client / VE Server，或从仓库执行 `.\gradlew.bat :ve-neoforge:runClient` 和 `.\gradlew.bat :ve-neoforge:runServer`（Linux 为 `./gradlew`）。开发启动结果不能替代独立发布 JAR。
4. 每轮记录平台、Java、NeoForge、配置名、是否装探针、数据包优先级和测试编号。服务端使用 `stop` 正常结束。检查双方 `logs/latest.log`，必要时查看 `logs/debug.log` 与 `crash-reports/`。摘录 Mod ID/版本、服务端 `Done`、实际登录、数据库 ready/closed，以及异常堆栈或行为录像。重点查 `Missing mandatory dependencies`、`NoClassDefFoundError`、`InvalidDist`、`MixinApplyError`、`UnsatisfiedLinkError` 和配方解析失败。保留截图或动作前后的物品计数作为行为证据，提交报告时去除账号、地址及坐标等敏感信息。

### I04–I06 发布包与数据库

先用 `base` 客户端到主菜单，核对 Mods 中 `victoria_economics` 版本，然后连接 `base` 独立专用服务端进入世界。单独在客户端只停留主菜单前后，确认客户端目录没有 `ve-economy.sqlite`；开启单人世界会启动集成服务端，应按另一场景记录。

服务端首次启动后查 `Victoria Economics database ready at` 和 `Done`，确认实际路径为 `<level-name>/victoria_economics/ve-economy.sqlite`。执行 `stop` 并确认 `Victoria Economics database closed`。在**一次性世界、服务端完全停止时**，可用 Python 的 SQLite API 写入不改变 schema 的保留性测试值。先确认路径已存在，用读写 URI 避免误创建库。将以下示例中的实例和世界路径换成实际值。

```powershell
@'
from pathlib import Path
import sqlite3
path = Path("modpack/run/base-server/world/victoria_economics/ve-economy.sqlite").resolve()
with sqlite3.connect(path.as_uri() + "?mode=rw", uri=True) as db:
    db.execute("PRAGMA user_version = 808")
    db.commit()
    print(db.execute("PRAGMA user_version").fetchone())
    print(db.execute("SELECT * FROM ve_schema_identity").fetchone())
'@ | python -
```

用同实例同世界重启、登录、正常停止，再将示例改为 `mode=ro`，删除设置 `user_version` 和 `commit` 两行，查询并比对 `808`、原指纹及 `PRAGMA quick_check` 的 `ok`。更换 `level-name` 启动新世界，验证新路径、初始 `user_version=0` 和第一库仍为 `808`。保留错误数据库及 sidecar 供诊断。确认健康库仅因当前 Schema 变化而不兼容时，按[持久化规范](../architecture/VE-Persistence-Design-v1.0.md)停机迁出旧库及相关文件后才手动重置。

### INIT-08.1 YAWP 与 LDLib2

Y01～Y09 的独立复验按 [YAWP 专项人工指南](INIT-08-YAWP-manual-guide.md)执行，实际结果填写[专项追踪表](INIT-08-YAWP-tracking.md)。

使用 `foundation` 服务端、同配置客户端和独立探针；准备 OP、普通成员、普通陌生玩家三个身份，角色可轮流测试。选一处空白测试地形，按示例坐标建父区与两层子区，若高度需调整则相应平移。创建、Flag 管理见官方命令文档。

```text
/yawp dim minecraft:overworld create local ve_init08_parent Cuboid 100 64 100 116 80 116
/yawp dim minecraft:overworld create local ve_init08_lower Cuboid 100 64 100 116 70 116 ve_init08_parent
/yawp dim minecraft:overworld create local ve_init08_upper Cuboid 100 71 100 116 80 116 ve_init08_parent
/yawp local minecraft:overworld ve_init08_lower add flag break-blocks
/yawp flag local minecraft:overworld ve_init08_lower break-blocks state Denied
```

容器和交互 Flag 从锁定版本的命令补全选择；使用区域 info 的交互 CLI 分配成员。界面使用 `/ve_init08 ui`，模拟有效值为数字 `1`–`9` 与 1–16 位英文字母。YAWP 精确命令参考 [Local Regions](https://z0rdak.github.io/yawp-docs/docs/commands/region/local-commands) · [Dimensional Regions](https://z0rdak.github.io/yawp-docs/docs/commands/region/dimension-commands) · [Flag Commands](https://z0rdak.github.io/yawp-docs/docs/commands/flag/flag-commands)。

| 编号 | 操作、预期及证据 | 当前结果 |
|---|---|---|
| Y01 | 创建三箱体；尝试重复名再删除一临时区域。通过信息命令记下存在/不存在，失败命令后权限不变。 | **延期至对应业务领域**。区域接口已定位，留待专项验证。 |
| Y02 | 从箱内走到边界及外侧，在下界取相同坐标。对照区域可视化和回执，保护只作用当前维度与箱体范围。 | **延期至对应业务领域**。坐标/维度接口已定位，留待专项验证。 |
| Y03 | 对父区与子区配置不同 Flag，另尝试等层级部分重叠；记录插入成功或拒绝、实际优先级、继承规则，重跑同一点结果应一致。 | **延期至对应业务领域**。留待专项验证。 |
| Y04 | 对 test Flag 按 Denied、Allowed、Disabled 依次设定并查询，执行同一动作，截图匹配实际状态。 | **延期至对应业务领域**。Flag API 已定位，留待专项验证。 |
| Y05 | 同一点的同一动作分别由成员、陌生人、管理者执行；逐项记录角色行为，陌生人不得绕过 Denied 策略。 | **延期至对应业务领域**。留待专项验证。 |
| Y06 | 在同一 x/z 的 y=70/71 及箱外边界放测试块，分别设两层允许/禁止，用非 OP 核对上、下层隔离。 | **延期至对应业务领域**。留待专项验证。 |
| Y07 | 普通成员尝试授予 Owner、修改 Flag、破坏方块、开容器和交互；管理权限必须被拒绝，资源按实际成员策略保护。保留拒绝回执与物品计数。 | **延期至对应业务领域**。留待专项验证。 |
| Y08 | 正常停止并重启同世界，再查询区域、成员和 Flag，核对三项均保留。 | **延期至对应业务领域**。留待专项验证。 |
| Y09 | 发布 JAR 存在区域 Create、Remove、UpdateArea、Rename 和 Flag 事件。当前没有装监听探针；跨资源一致性与事件运行未覆盖。 | **延期至对应业务领域**。事件存在已核实，运行未覆盖。 |
| Y10 | 按 P11、V05、V06 在区域内外各布置相同机器，核对世界作用点和执行者。不应允许主体通过假玩家、载具中心或跨界绕过保护。 | **延期至对应业务领域**。留待专项验证。 |
| UI01 | 运行命令，打开、关闭、重开，检查无空白、断线和 GUI 初始化错误。 | **延期至对应业务领域**。探针编译通过，留待专项验证。 |
| UI02 | 在输入与测试列表间反复切换，两个页面内容各自可交互。 | **延期至对应业务领域**。探针编译通过，留待专项验证。 |
| UI03 | 滚动 30 行直到最后一条再返回，核对编号和可视区域。 | **延期至对应业务领域**。合成列表已编译，留待专项验证。 |
| UI04 | 依次发送 `1/sample`、`0/sample`、`10/sample`、`1/1!`，只有第一组增加计数，其他返回拒绝。 | **延期至对应业务领域**。服务端校验已编译，留待专项验证。 |
| UI05 | 普通玩家尝试提交合法输入，服务端拒绝且计数不增；OP 测合法与非法请求。探针未覆盖自制客户端注入的任意封包。 | **延期至对应业务领域**。明确的服务端权限及单向同步已编译，运行留待专项验证；任意封包未覆盖。 |
| UI06 | 提交 `1/fail` 看模拟失败，再快速连续两次提交相同有效组合，计数只加一次；请求后立即关闭或断线，重开后无旧回执。 | **延期至对应业务领域**。已编译网络异步回执，模拟业务失败；留待专项验证。 |
| UI07 | 提交新组合触发一次刷新；闲置、切页不应自行加计数。可抓取调试计数作证。 | **延期至对应业务领域**。无数据库调用，留待专项验证。 |
| UI08 | 发布 JAR 可用通用绘制和 `GraphView`。本阶段未构建专业时间序列控件或做视觉验证。 | **延期至对应业务领域**。源码可行性检查通过，时间序列未覆盖。 |
| UI09 | 在 zh_cn 与 en_us 切换并重开，核对所有输入页标签和回执；列表是固定合成文本。 | **延期至对应业务领域**。两种语言资源已构建，留待专项验证。 |
| UI10 | 确认 `foundation` 专用服务端加载探针并处理两种语言客户端请求，日志无客户端渲染类加载错误。 | **延期至对应业务领域**。编译与隔离检查通过，留待专项验证。 |

### INIT-08.2 Create、Farmer's Delight、JEI

在 `industry` 测试世界的 `datapacks/` 放入 [ve_init08_recipes](../../modpack/datapacks/ve_init08_recipes)，完成 P03、P05 后再加入 [ve_init08_block_chain](../../modpack/datapacks/ve_init08_block_chain) 与 [ve_init08_crop_tag](../../modpack/datapacks/ve_init08_crop_tag)。用 `/datapack list enabled` 确认覆盖包排在后面，必要时用 `/datapack enable "file/ve_init08_block_chain" last`；`/reload` 后重新连接并检查配方错误。测试结束弃用测试世界。

| 编号 | 操作、预期及证据 | 当前结果 |
|---|---|---|
| P01 | 启动 `industry` 两端，记录 Create、FD、JEI 与嵌套/必需组件；确认专用服务端没装 JEI 和 MezzConfig，客户端可连接。 | **延期至对应业务领域**。发行/依赖闭包通过，留待专项验证。 |
| P02 | 普通构建检查 VE 发布 JAR 的 Mod Metadata 和嵌套项目；独立探针构建使用锁定 API。 | **自动化验收通过**。自动化及归档检查通过。 |
| P03 | 用已通电/转动的成对粉碎轮输入蓝色带釉陶瓦，预期产出蓝色染料，录下实际数量与 JEI 加工页。 | **延期至对应业务领域**。数据包和发行配方形状静态核对，留待专项验证。 |
| P04 | 加启 blocking 包并重载，重复给料，预期对应 Create 粉碎反应与加工分类消失。探针 JEI 的独立展示分类作为对照仍可存在。验证其他正常配方不受影响。 | **延期至对应业务领域**。NeoForge FalseCondition 已在当前发行物定位，游戏结果留待专项验证。 |
| P05 | 砧板放野卷心菜，用刀切，预期两份卷心菜种子。记录移除配方包后原版行为、是否有解析告警。 | **延期至对应业务领域**。发行配方字段静态核对，留待专项验证。 |
| P06 | 同架收割机并排收成熟小麦和胡萝卜，启用标签包后胡萝卜保留、小麦正常；移除后重复作为对照。 | **延期至对应业务领域**。收割标签与控制点已定位，留待专项验证。 |
| P07 | 源码定位 `HarvesterMovementBehaviour`、`DrillMovementBehaviour`、`DeployerFakePlayer`、`DeployerHandler`。固态/移动作业分别进入 P11 与 V05，其他设备未覆盖。 | **延期至对应业务领域**。通过源码定位，运行留待专项验证。 |
| P08 | 在测试区分别将粉碎轮接合、切断离合器并保留同一输入，记录是否进料/产出。该对照只验证一个设备的可控许可边界；正式通用权限 API 尚未证实。 | **延期至对应业务领域**。留待专项验证；通用设备授权未覆盖。 |
| P09 | 在允许的转速范围选择两档，给相同粉碎配方记录完成时间/Tick，记录失速行为与测量限制。 | **延期至对应业务领域**。留待专项验证；未建立通用效率模型。 |
| P10 | 在装探针的 JEI 搜索蓝色染料配方，核对有 VE INIT-08 display probe 分类及正确输入/输出。另跑无 JEI 的 `foundation`，应仍可使用 UI。 | **延期至对应业务领域**。JEI 探针编译通过，留待专项验证。 |
| P11 | 将机械手、漏斗相连的容器、钻头及收割机放在允许区，分别对允许/拒绝区实际方块操作，固定与移动各测、普通/授权/伪玩家各记。拒绝区不应掉落、转移物品或改变方块。任一绕行出现时记录机器、落点和库存差异，暂停相关用法。 | **延期至对应业务领域**。留待专项验证，禁止开放未经验证的受控路径。 |
| P12 | 将样本分开放入设备、带上和容器，记序列和数量；停机重启，再通电并统计是否有非预期损失或复制。 | **延期至对应业务领域**。留待专项验证。 |

### INIT-08.3 Sable 与 Create: Aeronautics

只用 `vehicles` 的隔离客户端与独立服务端。保存每种工况的录像、服务端日志与数量表；其中任何权限绕行、保存异常、重复物品或者明显失稳都应使实验保持隔离。

| 编号 | 操作、预期及证据 | 当前结果 |
|---|---|---|
| V01 | 两端加载锁定 Sable/Aeronautics/Create，核对 companion、Veil、offroad 等，再用普通客户端尝试连接。 | **实验性功能待验证**。依赖闭包通过，联合运行留待专项验证。 |
| V02 | 搭最小有动力轮式载具，普通玩家启动、转弯、停车，记录实际控制权和转向。 | **实验性功能待验证**。留待专项验证。 |
| V03 | 在空白测试点装一个移动钻头及一台收割机，显式驾驶经过石块/成熟作物，记录是否产生物品。 | **实验性功能待验证**。留待专项验证。 |
| V04 | 测空座、下车、主动断线后经过样本，计数不应增长；若仍能作业，为稳定接入阻塞。 | **实验性功能待验证**。留待专项验证，限制机制未证实。 |
| V05 | 同一装置越过 YAWP 允许及拒绝地块，用非 OP 记录两侧方块及实际产生物；拒绝地块不得受到影响。 | **实验性功能待验证**。留待专项验证，保护机制未证实。 |
| V06 | 车体停在允许区，机械探出边界及旋转 90°/180°，以目标世界方块判定权限并重复对照。 | **实验性功能待验证**。留待专项验证。 |
| V07 | 载具加入已计数物品，停车、保存、重启，比较位置、方块、库存和装置状态。 | **实验性功能待验证**。留待专项验证。 |
| V08 | 行驶跨区块，离开模拟距离让区块卸载，返回后检查姿态及库存，确认无自动作业或复制。 | **实验性功能待验证**。留待专项验证。 |
| V09 | 两账号分组互换车手和乘客，尝试接管和对拒绝格作业，记录实际被授权的执行身份。 | **实验性功能待验证**。留待专项验证。 |
| V10 | 同等区块与玩家数下比较 0、1、若干载具的平均/峰值 MSPT、TPS、进程内存，记录采样时长、硬件、JVM 参数和场景，不先设合格数值。 | **实验性功能待验证**。留待专项验证。 |

### INIT-08.4 squaremap 与 OpenMap

装了探针的 `stable` 专用服务端使用 `http://127.0.0.1:8080`。地图只在服务端本机手动查看，禁止对外开放端口、复制快照到公开目录或使用实际私人坐标。OpenMap 使用另一组实例。squaremap 服务器命令由 OP 执行 `/ve_init08 map seed`、`move`、`clear`。若某维度未启用，应给出明确错误；启用第二测试维度后才能继续比对投影归属。

| 编号 | 操作、预期及证据 | 当前结果 |
|---|---|---|
| MAP01 | 专用服务端用浏览器打开回环地址，从另一台机器尝试直连端口应失败。用系统监听列表确认绑定 `127.0.0.1:8080`。 | **延期至对应业务领域**。配置键与安装已验证，运行留待专项验证。 |
| MAP02 | seed 后查看合成 POI，move 后确认位置变化，clear 后刷新消失；记录截图和 Web 请求。 | **延期至对应业务领域**。探针调用已编译，留待专项验证。 |
| MAP03 | seed 产生闭合多边形，切换到其他启用维度确认无该层；在第二维度 seed 后核对可独立 clear。 | **延期至对应业务领域**。按维度 API 已编译，留待专项验证。 |
| MAP04 | 核对合成路线折线和标签，move 后终点变化，clear 后消失。 | **延期至对应业务领域**。探针调用已编译，留待专项验证。 |
| MAP05 | 记录 move 的可见延迟，确认只更新同一图层的 POI 与路线，区域多边形保持原位。重启后用 seed 重放同一合成快照，确认无重复标记。探针无持久投影源，自动恢复未覆盖。 | **延期至对应业务领域**。单标记更新已编译，留待专项验证；自动恢复未覆盖。 |
| MAP06 | 独立 `openmap` 双端手动创建、删除个人合成路标。用两账号确认彼此不见。这验证个人路标，不得外推到 VE 自定义层。 `addLayer` 已定位，当前无 VE 图层探针或服务端鉴权层。 | **实验性功能待验证**。源码和 JAR 已核实，路标/加载留待专项验证，自定义显示未覆盖。 |
| MAP07 | 对照 seed、move、clear 的合成投影，核对数据库无业务表或数据变化。渲染器切换暂无安全可用的服务端投影实现。 | **延期至对应业务领域**。squaremap 留待专项验证，跨渲染器未覆盖。 |
| MAP08 | 在相同世界及范围比较关地图和渲染地图时的 TPS/MSPT、内存与首屏、更新耗时，注明冷/暖缓存。 | **延期至对应业务领域**。留待专项验证。 |
| MAP09 | 在两账号在线时检查玩家点与敏感标记；从无授权客户端访问地图及其直接瓦片/标记 URL；核对 Web 应只允许服务器本机访问，清理后检查缓存与磁盘。OpenMap 仅使用合成个人路标。 | **延期至对应业务领域**。仅确认回环/关闭追踪配置；运行数据隔离留待专项验证。 |

### INIT-08.5 最终整合

| 编号 | 验收、证据和剩余事项 | 当前结果 |
|---|---|---|
| I01 | Windows 以 `CI=true` 执行 `.\gradlew.bat clean build --no-build-cache --console=plain`。Gradle 三模块方向任务通过。JUnit/AssertJ、jqwik 和 ArchUnit 共 28 项，core 2、persistence 19、NeoForge 7，无失败与跳过。各模块的 `build/test-results/test`、`build/reports/jacoco/test` 有 XML 与 HTML。 | **自动化验收通过**。本地通过。 |
| I02 | 下载并核对 11 个锁定发行 JAR 的 SHA-512；NeoForge 测试覆盖 6 配置 × 2 物理端的硬依赖与冲突，实装验证每端文件和配置，重跑稳定服务端零写入。安装器拒绝损坏缓存且不写入实例，也拒绝混入载具实验与无 LDLib2 的探针。 | **自动化验收通过**。本地通过。 |
| I03 | VE JAR 内只有两个内部模块和 SQLite JDBC 3.53.4.0 的三个嵌套 JAR，检查 Windows/Linux x86_64 原生库及服务发现。VE 元数据只声明 NeoForge 和 Minecraft；第三方模组、探针、数据包和测试库均未进入。Windows 已执行打包后的 JDBC 测试，实际游戏环境见 I05–I06。 | **自动化验收通过**。打包与 Windows 本地驱动测试通过。 |
| I04 | 新独立 NeoForge 客户端加载本次发布 JAR，进入世界，保存日志。 | **延期至对应业务领域**。单独的 base 客户端场景留作发布回归，稳定包客户端联机见 I07。 |
| I05 | 独立服务端加载本次 JAR、客户端连接、正常停止；记录 `Done`、VE 和关闭日志。 | **负责人确认人工验收通过**。独立服务端发布 JAR 已加载，关闭 INIT-04 延期项。 |
| I06 | 按上面的数据库步骤验证初始化、正常关闭、同世界状态保留、第二世界隔离、客户端主菜单不建库。 | **负责人确认人工验收通过**。初始化、关闭、同世界重启保留获确认，关闭 INIT-07 延期项。第二世界隔离及客户端负向场景留作持久化回归。 |
| I07 | 干净 `stable` 两端启动、联机、核心功能覆盖和重启。记录实际所装文件与前面人工结果，最后确认不带探针也可重启。 | **负责人确认人工验收通过**。双端启动、连接及主体模组基础功能获确认。全包重启和深度行为留作发布回归。 |
| I08 | 对照 `foundation` 探针（无 JEI/squaremap）、`industry` 探针（无 squaremap）、`stable` 探针及无探针稳定包。服务端应不解析 JEI 客户端类型。 | **延期至对应业务领域**。静态端别、隔离和文件准备通过，留待专项验证。 |
| I09 | 汇总 Y05–Y07、Y10、P04、P06、P11、V04–V06、MAP09 的反向证据。安全失败路径维持隔离或暂停对应玩法。 | **延期至对应业务领域**。留待专项验证。 |
| I10 | 检查 Git diff、相对链接、安装指南、锁和 ADR。 | **自动化验收通过**。本地通过。 |
| I11 | 使用现有 CI 的构建入口做 Windows 本地等价构建。INIT-08 云端 Windows/Linux、报告与 JAR 上传需获授权提交推送后核对。 | **自动化验收通过**。本地构建结果见 I01；云端结果及产物以对应提交的 GitHub Actions 为准。 |

## 最终分类及后续归属

| 分类 | 数量 |
|---|---:|
| 自动化验收通过 | 6 |
| 负责人确认人工验收通过 | 3 |
| 延期至对应业务领域 | 42 |
| 实验性功能待验证 | 11 |
| 不适用 | 0 |

- 区域、产权与作业权限覆盖 Y 系列和 P11。工业、农业与配方覆盖其余延期 P 项，包括设备许可、速率、资源绕行和库存重启。
- GUI 对应 UI 系列。地图对应用于授权投影、恢复、隐私及性能的 MAP 项。发布与持久化回归覆盖 I04、I06 与 I07 的附加场景、I08 和 I09。
- 载具 V 系列和 OpenMap MAP06 留在隔离实验，包括载具持久化、跨区权限和性能。验收探针和数据包仅用于一次性实例。

INIT-01 至 INIT-08 初始化阶段关闭。INIT-08 最低验收仅覆盖上述确认与自动化证据。
