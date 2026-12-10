# ADR-001：Gradle 三模块构建与单 JAR 发布

- **状态** Accepted
- **记录日期** 2026-12-10
- **依据** [总体设计 V1.1](../design/VE-Server-Design-v1.1.md)第 8.1 节、ARCH-17～22
- **实现** INIT-04，提交 `654c5ea456d47c97a3b0830314eaf37e7bffc5ac`

## 背景

INIT-03 从单模块 NeoForge MDK 起步。设计要求纯 Java 业务核心能独立构建和测试，同时维持一个可部署的 Mod JAR。

## 决策

- 根 Gradle 工程统一配置 Java 21 Toolchain，使用 Version Catalog 和现有 Wrapper。
- `ve-core` 无内部项目依赖，`ve-persistence` 依赖 `ve-core`，`ve-neoforge` 依赖前两者。游戏与加载器依赖留在游戏适配侧。
- 开发启动由 ModDevGradle 的 `additionalRuntimeClasspath` 提供内部库。发布使用 `jarJar` 将两个具有独立 Java 模块名的内部库嵌入 `victoria_economics-0.1.0.jar`。

## 取舍

单模块可减少构建配置，但无法提供同样的 Gradle 依赖边界。分别部署内部 JAR 会增加部署和版本配对步骤。采用 Jar-in-Jar 后，需分别验证开发类路径和发布包加载。

## 验收

INIT-04 的根工程与子模块构建、依赖方向、内部库打包和开发环境启动已通过验收。负责人确认最终发布 JAR 可在独立 NeoForge 客户端加载。独立服务端的发布 JAR 加载推迟至 INIT-08，仍待人工验收。[当前构建与验收说明](../../README.md)
