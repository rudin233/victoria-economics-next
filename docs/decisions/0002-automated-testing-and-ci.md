# ADR-002：自动化测试与持续集成

- **状态** Accepted
- **记录日期** 2026-12-10
- **依据** [总体设计 V1.1](../design/VE-Server-Design-v1.1.md)第 8.4 节、ARCH-24～26、ARCH-28
- **实现** INIT-05，提交 `e5a14d7e226728a93a1c5d66dc89bc5d6a39bd85`

## 背景

各模块需要可独立执行的测试。日常构建需要验证依赖方向、基础测试能力和部署产物，实际游戏运行由负责人手动验收。

## 决策

- 三个模块通过 JUnit Platform 运行测试。JUnit Jupiter 和 AssertJ 提供单元测试与断言，`ve-core` 使用 jqwik 运行属性测试，`ve-neoforge` 使用 ArchUnit 检查字节码。
- `verifyModuleDependencies` 作为 Gradle `check` 的一部分，检查生产编译和运行时依赖图。架构规则通过合规和违规夹具验收，有生产类时再扫描相应字节码。
- 各模块输出 JaCoCo HTML 和 XML，当前无最低覆盖率阈值。测试依赖限定在测试作用域。
- GitHub Actions 使用 Java 21 和 Gradle Wrapper，在推送至 `main` 或以 `main` 为拉取请求目标时执行 `clean build`。测试失败使构建失败。工作流保留可用测试和覆盖率报告，成功后上传单一发布 JAR。

## 取舍

Gradle 检查能覆盖空模块和传递制品依赖，ArchUnit 补充类型引用检查。纯 JVM 测试可快速反馈，游戏加载、世界交互和真实数据库恢复仍需对应的专项验证。

## 验收

INIT-05 本地报告为 7 通过、1 跳过、0 失败。因 `ve-core` 和 `ve-persistence` 没有生产类，生产字节码扫描跳过。故意失败的断言和反向项目依赖均被构建拒绝。该提交的云端构建已通过，测试及覆盖率报告和发布 JAR 已上传。[INIT-05 云端构建](https://github.com/rudin233/victoria-economics-next/actions/runs/48478611998)
