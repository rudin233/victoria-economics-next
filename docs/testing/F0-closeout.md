# F0 正式关闭报告

2026-12-17 · 负责人认可工程交付，批准延期实际游戏联合验收。F0 已关闭，进入 F1-P0 离线经济模型研究。GitHub 归档操作待独立授权。正式业务实现另批。

## 交付与证据

- [正式规范与索引](../design/README.md)涵盖 FIN-01～120、总体 V2.0、公共时间 V1.2 和 [F0-D01～08](../design/F0-A-decisions.md)。PLC-01～12 原文缺失，延期且未逐条核验。
- [finance](../../modpack/README.md) 为默认开发目标。安装器的 list、fetch、install 省略 profile 时选择 finance，显式配置优先。旧 stable、实验锁和 [INIT-08](INIT-08-acceptance.md) 证据保留。正式运营需实机补验和负责人确认。
- [F0-C 首轮记录](../development/F0-B-recommendations.md)的 108 项和本轮 108 项是同一套回归的两次执行。最终 Windows 构建使用 Java 21、Wrapper 9.2.1，临时 init script 只重定向各项目输出到 `build/f0-final/<模块或 root>`，保留原始构建目录。

```powershell
.\gradlew.bat -I .gradle/f0-final.init.gradle clean build --no-build-cache --no-configuration-cache --console=plain
python modpack/manage.py list --side client
python modpack/manage.py list --side server
python modpack/manage.py fetch --side both --cache .gradle/init08-research
git diff --check
git diff --cached --check
```

| 检查 | 实际结果 |
|---|---|
| Gradle | 成功，45 秒，29 项任务中 25 执行、4 项 UP-TO-DATE，NeoForm 使用中间缓存。三模块 verifyModuleDependencies、测试和 JaCoCo 执行 |
| JUnit XML | core 7、persistence 78、neoforge 23，共 108 项通过，失败、错误、跳过均为 0。含 ArchUnit 4 项、SqlitePackagingTest 与七种配置双端闭包 |
| 发布 JAR | SHA-256 `ebffb2498c0ebca9c7f88ba75903199dca86b8ff29fb98d9e85eb40976bb8b94`。ZIP 与三份嵌套库检查通过，未混入探针和测试类 |
| CLI 兼容 | Python 调用 list，client/server/both 省略参数与显式 finance 逐字节相同，分别 1/4/4 个上游文件，显式 stable 为 5/6/8。fetch 校验本地缓存 |
| 隔离安装 | 在临时目录分别执行 `install --side client` 和 `install --side server`，指定缓存、独立实例及本轮发布 JAR。按锁核对文件集合、SHA-512 和服务端地图配置，再以显式 finance 重装，均为零复制 |
| 运行时 | 实际游戏验收未执行，负责人批准延期。本轮无远程 CI 结果 |

## 延期补验清单

| 来源与时机 | 待完成内容 | 当前状态 |
|---|---|---|
| [F0 联合验收](F0-finance-acceptance.md)，正式运营前 | 独立服务端和客户端加载、联机、缺席模组、LDLib2、YAWP、squaremap，SQLite、经济时间、主体、账户、库存、双人交易和重启 | 未执行，负责人批准延期，不阻塞研究 |
| [M1 原延期](M1-closeout.md)，使用相关入口前 | 真实出库、拒绝与掉线、双人交易与权限隔离、联合闭环、目录 reload、整合包兼容和关闭开关。若 F0 补测覆盖同一场景，按证据逐项复核 | 沿用原记录，M1.5 默认关闭，风险接受限于已批范围 |
| 空间与设备业务开放前 | 重验实际几何、嵌套与越界、角色及外部修改、设备权利与占用、跨资源故障恢复 | 后续专项，基础联机不能替代 |
| 生产、资产及金融业务开放前 | 专项验证投入与来源、有效条件、时钟边界、停产及重放、授权、预留与交割、资金守恒和多人行为 | 待设计与独立验收，研究结果只支持选模 |

## GitHub 归档计划（未执行）

收尾时本地 `redesign/finance-v2`、main 与远程 main 同为 `584996ccef20c7d07b41d4afa1e98ab63fca83db`。`git ls-remote --heads origin` 未列出远程开发分支。归档分支 `archive/pre-finance-refactor-20261217` 在 `3fd6cec`，独立保留。以下命令仅供取得对应授权后使用。F1-P0 放在独立研究目录，单独归档。

```powershell
git status -sb
git branch -vv
git ls-remote --heads origin main redesign/finance-v2 archive/pre-finance-refactor-20261217
if ((git branch --show-current) -ne 'redesign/finance-v2') { throw 'Unexpected branch' }
git diff --cached --quiet
if ($LASTEXITCODE) { throw 'Inspect the existing index' }
$f0Paths = @(
    'AGENTS.md'
    'README.md'
    'docs/architecture/VE-Economic-Time-Design-v1.0.md'
    'docs/architecture/VE-Mod-Integration-Design-v1.0.md'
    'docs/architecture/architecture-overview.md'
    'docs/decisions/0004-third-party-integration.md'
    'docs/decisions/0005-economic-time.md'
    'docs/decisions/README.md'
    'docs/design/F0-A-decisions.md'
    'docs/design/README.md'
    'docs/design/VE-Core-Gameplay-Design-v2.0.md'
    'docs/design/VE-Economic-Actor-Design-v1.0.md'
    'docs/design/VE-M1-Foundation-Design-v1.0.md'
    'docs/design/VE-Server-Design-v2.0.md'
    'docs/development/F0-B-recommendations.md'
    'docs/development/VE-Development-Roadmap-v2.0.md'
    'docs/development/VE-M1-Codex-Implementation-Guide.md'
    'docs/research/finance-redesign/M2.1-reuse.md'
    'docs/research/finance-redesign/VE-Core-Gameplay-Design-v1.0.md'
    'docs/research/finance-redesign/VE-Core-Gameplay-Design-v2.0.md'
    'docs/research/finance-redesign/VE-Development-Roadmap-v2.0.md'
    'docs/research/finance-redesign/VE-Server-Design-v2.0-Revision-Proposal.md'
    'docs/testing/F0-closeout.md'
    'docs/testing/F0-finance-acceptance.md'
    'modpack/README.md'
    'modpack/manage.py'
    've-neoforge/src/test/java/com/bbmurloc/victoriaeconomics/ModpackLockTest.java'
)
git add -- $f0Paths
if ($LASTEXITCODE) { throw 'Staging failed' }
git diff --cached --check
if ($LASTEXITCODE) { throw 'Review whitespace errors' }
git diff --cached --stat
git diff --cached
```

人工核实 27 个路径和回归证据。仅在提交与推送分别获准后执行相应命令。

```powershell
git commit -m "feat(foundation): complete finance-oriented redesign and modpack baseline"
if ($LASTEXITCODE) { throw 'Commit failed' }
git push -u origin redesign/finance-v2
```

推送开发分支本身不触发当前 [Build 工作流](../../.github/workflows/build.yml)。获准后在 [GitHub 比较页](https://github.com/rudin233/victoria-economics-next/compare/main...redesign/finance-v2) 创建仅含 F0 的 PR，保持开发分支在该提交，等待 Ubuntu 与 Windows 检查均通过。合并前复核远端 SHA、PR 差异及以下输出。

```powershell
git fetch origin main redesign/finance-v2
git rev-list --left-right --count origin/main...origin/redesign/finance-v2
git diff --stat origin/main...origin/redesign/finance-v2
```

若基线未变，计数应为 `0 1`。基线变化则重新核对并回归。取得合并授权后在 GitHub PR 选择 Create a merge commit，确认合并到 main，复核 main 的双平台构建。保留开发及历史分支。标签待单独授权和名称确认。
