# M1 联合验收

M1 的 SQLite 内部交易闭环已通过自动化。负责人确认 ET-15、单玩家在线认证和零余额开户、实际库存查询、正常铁锭入库及跨重启同请求重放通过。其余人工项目获准延期，证据范围见下表。 [阶段收尾报告](M1-closeout.md) · [设计追踪矩阵](M1-design-traceability.md)

## 已通过的人工验收

- **ET-15** 全员离线、改变昼夜、10 / 20 / 40 TPS 的一般变化、正常保存和关闭 SQLite、同世界重启与停机不补算均由负责人确认。 [实际时钟观察与日志](INIT-09-acceptance.md#et-15-独立服务端人工通过)
- **实际环境** Windows 独立服务端，Minecraft 1.21.1、NeoForge 21.1.268、Java 21、`online-mode=true`，玩家 BBMurloc，服务端目录 `VE-M1-Acceptance-Server`。停机后将既有隔离世界 `m1-review-a1` 重命名为 `m1-items-acceptance`，同步修改 `level-name` 以满足固定世界名校验，保留世界、玩家存档和经济账本。负责人使用 `-Dve.m1.items.acceptance=true` 和 `-Dve.m1.items.entry=0,100,0` 启动。实测 JAR 为 `build/m15-practical-verification-163644/ve-neoforge/libs/victoria_economics-0.1.0.jar`。
- **M1.1 / M1.2 / M1.4** 正版认证玩家成功登录，创建个人经济主体 `c02a604f-4d37-43e9-9f03-5c7338e00593` 和个人经济账户，初始余额为 0，个人库存查询成功，初始经济铁锭为 0。
- **M1.5 正常入库** 主背包槽 0 放入 8 个普通铁锭，执行以下命令。回执为 `DEPOSIT`、`ve:iron_ingot`、数量 3、槽 0、`CLOSED/FINALIZED`，明细 `practical-v1/SAVED`。负责人通过截图确认铁锭数量。

```text
/ve_items deposit c02a604f-4d37-43e9-9f03-5c7338e00593 ve:iron_ingot 0 3 2a4b6c8d-1234-4567-89ab-123456789abc
```

| 项目 | 入库前 | 入库后 | 正常重启、原样重放后 |
|---|---:|---:|---:|
| 玩家背包铁锭 | 8 | 5 | 5 |
| 经济库存铁锭 | 0 | 3 | 3 |
| 经济预留铁锭 | 0 | 0 | 0 |
| 铁锭合计 | 8 | 8 | 8 |

首次入库后，负责人正常关闭并重启同一世界，重新登录后原样重放。回执返回第一次的 Operation ID，仍为 `CLOSED/FINALIZED`。实体库存、经济库存、转换记录持久化及入库跨重启幂等性人工通过。上述真实会话证据限于该玩家、标准铁锭和所测路径。

## 负责人批准延期的人工项目

| 项目 | 证据与状态 |
|---|---|
| 真实物品出库 | 自动化通过，人工延期。真实 SQLite + 背包替身验证先扣后发及正常结案。 |
| 出库请求重放 | 自动化通过，人工延期。成功出库同请求重放只回原操作，替身发放次数不变。重启测试覆盖未知结果不会重新发放。 |
| 背包容量不足 | 静态代码验证，人工延期。指定槽必须为空且数量不得超过堆叠上限；自动化分别覆盖非空槽与上限，全背包填满场景未实测。 |
| 目标槽被占用 | 自动化通过，人工延期。替身非空目标槽拒绝，NBT 回读拒绝槽证据不匹配。 |
| 实物数量不足 | 自动化通过，人工延期。替身预检拒绝，无世界派发或资产变更。 |
| 经济库存不足 | 自动化通过，人工延期。真实 SQLite 可用量校验拒绝。 |
| 同请求 UUID 修改参数 | 自动化通过，人工延期。同一入库请求改数量被拒，未重复派发。 |
| 非标准商品和特殊组件 | 自动化通过，人工延期。目录、替身与 NBT 用例覆盖未知商品、错误物品及组件差异；NeoForge 实际组件拒绝路径仍待实测。 |
| 独立掉线重连 | 静态代码验证，人工延期。适配器在槽位变更前重验在线会话。已验正常停机后重登，独立掉线场景未验证。 |
| 双玩家内部交易 | 自动化通过，人工延期。真实 SQLite 验证定向交易、越权拒绝、原子性、重放及守恒，涉及正式玩家会话的两人检查仍延期。 |
| 两名玩家入库、交易、出库联合闭环 | 尚未验证联动验收。已有分段证据为实物入库人工通过、内部成交与替身出库自动化通过。 |
| Goods 目录实际 reload | 静态代码验证，人工延期。启动阶段加载并冻结目录，未发现动态替换入口；已有真实 SQLite 的启动和重启指纹测试。 |
| 稳定整合包进一步兼容性 | 尚未验证 M1.5 的进一步整合包兼容性。INIT-08 有既有最低客户端/服务端基线，Gradle 有锁定清单检查。 |
| 移除验收参数后的命令禁用 | 静态代码验证，人工延期。玩家转换分支检查缺省关闭的验收参数、独立在线服务端、固定世界名和入口坐标；管理员只读查询保留。 |
| 其他主体类型、授权管理及双玩家身份隔离 | 主体与授权的代表性真实 SQLite 用例通过；全部状态组合及游戏会话隔离仍未完整验证。 |

以下 A/B 步骤保留供负责人日后按需复验。延期项目已从 M1 阶段收尾和进入 M2 的门槛中移除。常规运营启用转换需要另行批准。

## A. 启停、开户和内部成交复验手册

本地开发、试玩及人工验收服新建、重部署或更新时均保留 `online-mode=false`、`enforce-secure-profile=false`，不得自动恢复在线认证。见[本地部署说明](../../modpack/README.md#本地测试服务端)。上方历史证据保持原环境记录。下方正向开户、交易和 B 节物品交割要求另行安排的在线认证专项。默认本地环境只能核对启动、时钟和未认证拒绝，不能据此标记认证专项通过。

### A1. 启停、身份和默认账本

1. 负责人准备新的一次性独立专用服务器目录和新世界，使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.268。将本次发布 JAR 放入 `mods/`，手动启动；开发环境入口是仓库根目录的 `.\gradlew.bat :ve-neoforge:runServer`。发现旧账本或 sidecar 时保留原文件，另选世界。
2. 在 `logs/latest.log` 核查 `Victoria Economics database ready`、`Victoria Economics clock ready`、`Victoria Economics M1 ledger ready; world item conversion acceptance enabled: false` 和 `Done`。如果经济初始化失败，按日志诊断并保留该世界账本。
3. 两名在线玩家各以自己的实际登录会话执行 `/ve_economy open <请求UUID>`，记录返回的主体 UUID 与账户 UUID。同账号重复相同请求，应返回同一主体和账户。没有专项资金引导设置的初始库，个人余额及库存均为零。执行 `/ve_economy balance <自己的Actor>` 和 `/ve_economy stock <自己的Actor> ve:iron_ingot` 核对。把 Actor 换成另一人的 UUID 应拒绝，控制台直接执行经济写命令也不具备玩家身份。代理授予/撤销和主体限制没有公开游戏命令，使用 [SQLite 自动化证据](M1-design-traceability.md) 验收。
4. 使用 `ve:unknown` 查询自己的库存，应报未知商品；已知四种商品 `ve:wheat`、`ve:coal`、`ve:iron_ingot`、`ve:bread` 可查询。由负责人使用服务器的普通 `reload` 后再核对目录与余额/库存没有变化。实际非标准堆叠转换归 B 类。
5. 由 OP 执行 `/ve_time_status`，或在服务端控制台执行 `ve_time_status`。间隔约十秒记录两次 C/T/B 和实际秒数。在无玩家在线时用控制台复测，再手动改变昼夜并记录。预期经济时间按有效服务端运行时间推进，改变昼夜不跳变时钟。执行 `stop`，查看 `Victoria Economics clock stopped` 与 `Victoria Economics database closed`；同世界重启后核对账户、库存和时钟，没有按离线时长补算。温和 TPS 变化如有可控条件再测，完整步骤见 [ET-15](INIT-09-acceptance.md)。本次已取得 ET-15 实际记录。

### A2. 使用独立夹具验证正向内部成交

默认新账本没有可用于正向成交的资产。在构建发布 JAR **之后**，通过测试源集的离线任务生成一份仅供验收的初始账本。该任务为两个实际在线认证 UUID 建主体和账户，赋予卖方 20 件经济铁锭、买方 500.00 VE，卖方余额 0.00，双方预留均为 0。它只向新的 Gradle 构建子目录写入夹具，输出独立 SQLite 一致快照；不连接 Minecraft。正式 JAR 没有测试发币或增库存命令。

```powershell
# 预先给这两个变量设置两名在线认证玩家的 UUID，随后从仓库根目录运行
.\gradlew.bat :ve-persistence:prepareM1Acceptance "-PveAcceptanceSeller=$sellerPlayer" "-PveAcceptanceBuyer=$buyerPlayer"
```

用一套**停止运行**的独立验收实例，将 `server.properties` 的 `level-name` 设为尚不存在的专用世界名，例如 `m1-review-trade`。把工具打印的 **`ve-economy.sqlite` 快照**复制到该新世界的 `victoria_economics/ve-economy.sqlite`，再手动启动。先核实世界路径全新且目标文件不存在。不要复制工具运行中的源库，也不要清理原账本。构建目录会随 `clean` 清理，使用快照前不要再执行 `clean`。命令参数中的 Actor UUID 使用工具输出或 `open` 返回的主体 UUID；每项新请求使用新的 UUID，重放场景复用原 UUID。

| 玩家与实际命令 | 预期结果 |
|---|---|
| A `/ve_economy offer <A的Actor> <B的Actor> ve:iron_ingot 10 200.00 <请求1>` | 返回 OPEN 提议及提议 UUID，A 铁锭总量 20、预留 10、可用 10。B 无资金预留。 |
| A、B 分别执行 `/ve_economy offers <自己的Actor> 10 0` | 双方分页均可见同一提议，与提议无关的 Actor 无权读取这一页。后续页用已输出的 cursor 作为第三个参数。 |
| A 尝试以 A 方主体执行 `/ve_economy accept <A的Actor> <提议UUID> <请求2>` | 拒绝，仍为 OPEN；A 的库存预留及余额保持。 |
| B `/ve_economy accept <B的Actor> <提议UUID> <请求3>` | 返回 Settlement UUID。A/B 余额分别为 20,000/30,000 最小单位，铁锭各 10，资金与商品预留均为 0。 |
| B 原样重试接受命令，再换新的请求 UUID 试一次 | 两次返回原 Settlement UUID。余额、库存和预留不变。 |
| A 再提出新报价后执行 `/ve_economy cancel <A的Actor> <新提议UUID> <请求4>`，或由 B 用 `/ve_economy decline <B的Actor> <新提议UUID> <请求5>` | 分别验证 CANCELLED 或 DECLINED。用不同提议测试两条分支，预留归零，余额不动；随后接受应拒绝。 |
| B `/ve_economy transfer <B的Actor> <A的Actor> 1.25 <请求6>` | A/B 余额为 20,125/29,875 最小单位；同请求重放不变，把同请求金额改为 1.26 应拒绝。 |

使用 `balance`、`stock`、`offers` 的输出和截图记录每步结果。普通业务拒绝主要回显在游戏聊天中，`latest.log` 用于核对启动、关闭和异常，例如 `Economic operation failed`。未知提交或隔离标记出现时保留日志与文件，不在人工验收中清除标记或直接补发。正常关闭并重启同一个夹具世界后，用查询和一次同请求重放确认稳定结果。该场景只验收内部库存和交易命令。

## B. M1.5 V1.1 隔离世界复验手册

如需复验，可使用发布 JAR、独立 NeoForge 21.1.268 实例、Java 21 和一次性隔离世界。实际已通过的场景见本页上方。

1. 仅在另行批准的在线认证专项环境中，停服后为新实例设置 `level-name=m1-items-acceptance`。确认该目录为本次验收新建。在 `user_jvm_args.txt` 加入以下 JVM 参数，坐标改为主世界可安全站立的固定位置（半径四格）。由负责人执行独立服务端的 `run.bat nogui` 并连接。核对 `logs/latest.log` 中 `world item conversion acceptance enabled: true`。

   ```text
   -Dve.m1.items.acceptance=true
   -Dve.m1.items.entry=0,80,0
   ```

2. 玩家以生存或冒险模式在入口范围关闭容器菜单、清空光标。执行 `/ve_economy open <新请求UUID>` 并记录 Actor UUID。`/ve_economy stock <Actor> ve:iron_ingot` 初始为 0。请求号可用 PowerShell `[guid]::NewGuid()` 生成。每次新操作用新请求号，重放时复用原号和全部参数。

| 操作 | 预期 |
|---|---|
| 热键栏第 1 格放 8 个标准铁锭，执行 `/ve_items deposit <Actor> ve:iron_ingot 0 3 <请求A>` | 返回 `CLOSED/FINALIZED` 的操作 ID，槽 0 余 5，经济库存为 3。 |
| 原样重发请求 A，再用请求 A 改数量为 2 | 原样返回同一操作 ID 和终态，无第二次扣取或入账。改数量拒绝。 |
| 在槽 0 使用新请求入库 6 件，然后尝试入库一件已改名铁锭 | 均拒绝，背包与经济库存不变。`ve:unknown` 或用其他玩家 Actor 也应拒绝。 |
| 让槽 1（热键栏第 2 格）非空，执行 `/ve_items withdraw <Actor> ve:iron_ingot 1 2 <请求B>` | 拒绝，库存仍为 3。全背包填满时也应拒绝。 |
| 清空槽 1，以新请求出库 4 件；然后以另一个新请求 C 出库 2 件 | 4 件因经济库存不足而拒绝。2 件成功，槽 1 出现 2 个铁锭，经济库存为 1。原样重发请求 C，操作 ID 与数量不变。 |
| 玩家退出并用同一账号重登，再由负责人执行 `stop` 并重启同一世界 | 槽 0/1 和经济库存应保留，重复请求仍返回原操作。停机日志包含时钟及数据库正常关闭。ET-15 的 C/T/B 步骤沿用 A1。 |

使用 OP 或服务端控制台执行 `/ve_items pending`（最近 25 条）及 `/ve_items status <操作UUID>`。状态输出包含玩家 UUID、方向、商品、数量、槽位、状态、分类、经济刻和序号。若出现 `SAVE_UNCONFIRMED`、`WORLD_ERROR` 或未完结的 `WORLD_AUTHORIZED`，保存命令输出、`latest.log` 和同批世界与 SQLite 快照，请管理员核对。仅在正式 `playerdata/<玩家UUID>.dat` 中核对 `Inventory` 与 `NeoForgeData.ve_practical_item_operation`。后续转换可能覆盖标记。备份和临时文件只用于事故诊断。如果 SQLite 本身隔离，按[持久化规范](../architecture/VE-Persistence-Design-v1.0.md)保留现场。管理员不得根据一次失败提示重复发放或直接改数据库。补偿须另行批准并记录操作 ID 和原因。

同时完成 A2 后，可再用相同版本的隔离验收环境和新账本验证一名玩家入库、内部提议成交、另一名玩家出库。主背包外容器、第三方自动化、异步库存直写、单独世界回滚或硬件故障不属于 V1.1 启用验收。移除 JVM 验收参数并重新手动启动后，玩家转换命令应不可用；管理员只读查询仍可使用。

## M1.5 V1.1 实测 JAR 的构建证据

- Windows 11、Java 21.0.12、Gradle 9.2.1。独立构建目录执行 `clean build --no-build-cache --no-configuration-cache` 成功，三模块共 108 个用例，无失败或跳过。core 7、persistence 78、NeoForge 23，均生成 JaCoCo HTML/XML。
- `PracticalItemConversionTest` 16 个用例使用真实临时 SQLite 与背包替身。验证入库和出库顺序、重复/并发、普通取消、入库写失败、未知 COMMIT 实际提交与未提交两个分支、出库发放异常及保存未确认、重开后不重复操作。既有测试继续运行。
- `PlayerItemSnapshotTest` 3 个用例以临时 NBT 文件运行正式判定代码，覆盖唯一标记、空槽、组件、版本、重复槽、损坏文件与旧备份。历史技术试验 12 个 JVM 用例保留。该自动化证据范围为文件判定；已实测的入库和正常重启见本页上方。
- 发布 JAR 内含生产转换类、Access Transformer、Mod Metadata、两个内部模块和 SQLite 驱动；JAR 与内嵌 JAR 检查排除测试框架、测试类和探针。依赖方向及 ArchUnit 检查通过。该构建过程只运行普通 JVM 测试。最终回归与制品核对见 [阶段收尾报告](M1-closeout.md)。

## 第一轮审查的历史自动化证据

- 探查、回归和发布包检查不涉及启动游戏。保存/附件研究依据锁定源码，模拟 receipt 测试仅验证协调逻辑。
- 当前轮增加了真正结算事务的 JDBC 未知提交双路径、补充写点的回滚与无残留检查、同键异内容与新键重复接受、混合行为的每步守恒断言。
- Windows Java 21，`clean build --no-build-cache` 成功。77 项通过，core 7、persistence 62、NeoForge 8，零失败零跳过，另有 18 组 jqwik 混合序列检查。13 处结算写入点注入全部回滚；真实子进程提交前/后终止用例和两种 JDBC 未知提交用例均通过。三模块均生成 JaCoCo HTML/XML。
- 已运行 `prepareM1Acceptance`，核对导出的独立 SQLite 快照通过完整性/外键检查，日历版本 2，个人初始资金及铁锭正确，尚无提议。验收工具及其他测试夹具未进入发布 JAR。Linux 云端 CI 和 A/B 的游戏步骤均未执行。
