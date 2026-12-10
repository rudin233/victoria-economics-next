# 开发与阶段验收流程

状态：INIT-06 推荐规范。适用于负责人、Codex 及其他开发者。

## 1. 项目与当前基线

- 新仓库：`rudin233/victoria-economics-next`；旧仓库 `rudin233/victoria-economics` 已归档，只作参考，不修改。
- Mod ID `victoria_economics`，名称 `Victoria Economics`，Group ID `com.bbmurloc.victoriaeconomics`，初始版本 `0.1.0`。
- INIT-03 提交为 `5d9910e`，INIT-04 提交为 `654c5ea456d47c97a3b0830314eaf37e7bffc5ac`。INIT-05 提交 `e5a14d7e226728a93a1c5d66dc89bc5d6a39bd85` 已推送至 `origin/main`。该提交的云端构建通过，报告及发布 JAR 均已上传。[INIT-05 云端构建](https://github.com/rudin233/victoria-economics-next/actions/runs/48478611998)

## 2. 一次开发迭代

INIT-08 最低验收及远程构建已关闭，专项和实验状态仍按[验收记录](../testing/INIT-08-acceptance.md)保留。下一阶段为 [INIT-09 公共经济时钟与模拟周期](../architecture/VE-Economic-Time-Design-v1.0.md)，排在 M1 之前，供后续经济领域共用。

1. 确定目标、业务规则、非目标、验收标准；涉及已确认规则的修改先批准并记录。
2. 检查 Git 状态、现有实现与相关文档；列出计划及可能风险。保留用户已有修改。
3. 按最小可验收范围实现，优先复用已有组件，控制新增依赖。遇到未定义业务规则则记录并提出选择，而非自行固化。
4. 执行适用的构建、测试、反向验证和产物检查，清除临时探针。更新相关文档和必要 ADR。
5. 提交验收报告，负责人完成必要的人工游戏测试；未执行项目标为待验收或经批准延期。
6. 得到明确提交授权后检查 diff、提交、推送；检查对应 GitHub Actions 实际结果。每阶段可单独追踪、回退，不自动开启下一阶段。

## 3. 开发命令（Windows PowerShell，根目录）

```powershell
git status --short
git diff --check
.\gradlew.bat clean build
.\gradlew.bat :ve-core:test :ve-persistence:test :ve-neoforge:test
```

CI 使用仓库 Gradle Wrapper；实际任务以构建文件为准。不直接修改生成产物解决源代码问题。

以下为负责人手动运行的任务，开发代理不得执行：

```powershell
.\gradlew.bat :ve-neoforge:runClient
.\gradlew.bat :ve-neoforge:runServer
.\gradlew.bat :ve-neoforge:runGameTestServer
```

IDEA 的八个共享运行配置保存在 `.run/`，包括 VE Client、VE Server、VE Build、VE Clean Build、VE DataGen、VE GameTest、VE Core Test、VE Persistence Test。保持路径可移植。DataGen 按实际任务授权执行，不得借此启动交互式游戏或绕过人工验收约束。

## 4. Git 和文档纪律

- 不要求每次开发都新建分支，按负责人指定的分支策略工作；未经授权不提交、不推送、不强制推送、不重写历史、不清除用户修改。
- 推荐提交前缀：`feat`、`fix`、`refactor`、`test`、`docs`、`chore`；信息描述目的及阶段。不要将其他任务或秘密混入提交。
- 不提交 `.idea/`、个人配置、缓存、`build/`、运行存档、日志、数据库或凭据。共享 `.run/` 和 Gradle Wrapper 等工程配置除外。
- 业务设计放 `docs/design/`；架构说明放 `docs/architecture/`；重大决策放 `docs/decisions/`；开发与测试规则分别放 `docs/development/` 和 `docs/testing/`。README 只维护入口、构建、使用与当前重要待办。
- ADR 记录背景、决策、取舍及状态；已接受决策被替换时保留历史并标记 Superseded。Wiki 随功能更新，区分实际功能与计划。

## 5. 验收报告模板

```text
阶段 / 任务：
基线 Commit 与工作区：
修改范围及文件：
实现与设计一致性：
实际执行命令和结果：
测试数量（通过 / 失败 / 跳过）及跳过理由：
构建产物及检查：
未解决问题、风险、延期事项：
人工验收命令与检查项（如需）：
最终 Git 状态 / Commit / CI（如已授权）：
验收结论及证据边界：
```

游戏实际启动、UI 视觉检查和玩法测试由负责人手动执行；开发代理只分析日志和提供说明。INIT-08 已关闭独立服务端发布 JAR 加载延期项，其他项目按验收记录跟踪。
