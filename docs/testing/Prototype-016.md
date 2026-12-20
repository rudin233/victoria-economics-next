# Victoria Economics 0.16 集中试玩

适用 Java 21、Minecraft 1.21.1、NeoForge 21.1.268、finance 和 LDLib2 2.2.48。保留旧 0.12 实例。新版本的视觉、联机及设备行为等候人工验证。

## 启动独立环境

1. 关闭占用 25565 和 8080 端口的本机测试服。在仓库根目录使用 PowerShell 核对设置。新服沿用旧离线账号文件和白名单，不含旧世界、旧数据库和 EULA。仅供本机测试，离线名无法证明真实身份，勿开放端口。
2. 确认输出含 `-Dve.prototype=0.16`、`level-name=ve-prototype-016`、`online-mode=false`、`enforce-secure-profile=false`、`server-ip=127.0.0.1`、`white-list=true`。不要将新包放入 0.12 世界。启动步骤仅由负责人手动执行。

```powershell
$server = Resolve-Path modpack/run/prototype-016-server
$client = Resolve-Path modpack/run/prototype-016-client
$client.Path
Get-Content "$server/user_jvm_args.txt"
Select-String -Path "$server/server.properties" -Pattern '^(level-name|online-mode|enforce-secure-profile|server-ip|white-list)='
Push-Location -LiteralPath $server
try { .\run.bat nogui } finally { Pop-Location }
```

3. 首次运行如生成 eula.txt，先阅读协议，自行决定是否接受。同意时在新目录设 `eula=true` 后重启。等待 Done 和经济运行时就绪。若有指纹或目录错误，停服保留日志和完整实例。
4. 启动器游戏目录选择打印的 client 路径，按上述版本启动，使用原离线名直连 `127.0.0.1:25565`。服务端控制台用 `whitelist list` 核实。第二个账号用不同游戏目录和相同客户端 mods，必要时控制台 `whitelist add 名称`。普通玩家无需 OP。
5. OP 进服执行一次 `/vep init`。若其他玩家已登录，在初始化后按 V 刷新或输入 `/vep join`。此后登录自动领取，每人一次 1000 币，最多 12 人。初始化者已向 1 号农场和 2 号面包厂各投 200，个人可用 600。


## 观察与操作

1. 暂不开演示厂。V 或 `/vep ui` → 地区，跨几个 20 刻窗口刷新。检查三地人口、商业/本地/未就业人数、工资、财富与当期预算。工资均值来自已结束日，暂无样本时不要当作零工资。
2. 切换企业编号 91/92（平原）、93/94（西岭）、95/96（东岸）。查看居民所有权、工时、工资、库存和资金。只读页不应出现经营按钮。普通账号尝试 `/vep wage 91 5` 应被拒绝。
3. 回到 1 号农场，企业管理选工资档并确认，或用 `/vep wage 1 5`。开启生产，再改为 1 档，观察新批次报价与原批次结薪。0 和 6 应拒绝。2 号面包厂开工前核对采购上限和现货，观察销量和现金。
4. 两人各建同区农场并安装多条生产线，让总用工超过地区上限。比较同档多轮和不同档招聘，再主动停产，检查在制结清后本地岗位在有原料、资金和需求时恢复。长时间停产后复工检查设备效能不变。
5. 人工核对中英文和不同 GUI Scale、多人权限、设备保护与 YAWP、区块重载、迁移和重启。保留日志及实例，勿用旧库试升级。F0 联合验收仍延期。

[参数](../design/VE-Economic-Foundation-016.md) · [实验数据](prototype-016/README.md)
