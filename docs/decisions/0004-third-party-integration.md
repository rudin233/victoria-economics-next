# ADR-004 第三方模组、整合包与探针边界

- 状态：Accepted
- 日期：2026-12-10
- 关联：[INIT-08 集成规范](../architecture/VE-Mod-Integration-Design-v1.0.md) · [ADR-001](0001-gradle-multi-project.md) · [ADR-003](0003-sqlite-persistence.md)

## 决策

- VE 自研统一货币账本。YAWP 管理空间保护，Minecraft 和 Create 管理世界状态，GUI、JEI 和地图消费相应的展示数据。货币、产权及跨资源事务的实现留给对应业务阶段。
- 保留三模块。第三方适配只能位于 `ve-neoforge`。稳定包和实验包均使用独立安装的原始发行 JAR，VE 发布 JAR 继续内嵌两个内部模块和 SQLite JDBC。
- [安装清单](../../modpack/README.md)按发行文件锁定 SHA-512、安装侧、实际 Mod ID 和嵌套依赖。锁来自官方发布信息和实际 JAR。按物理端分别解析所需的依赖，三个实验模组仅出现在隔离配置。Farmer's Delight 采用满足当前 NeoForge 约束的 1.3.4；JEI 的版本范围依照当前 FML 兼容映射进行静态检查。
- 确需编译外部 API 的 LDLib2、JEI 和 squaremap 仅用于显式构建的独立验收探针。普通 Gradle 构建和 VE 发布物保持原有依赖边界。探针及独立数据包只用于可丢弃实例，验收结束后从实例和交付范围清理。
- squaremap 本地监听且禁用玩家追踪，测试投影只含合成数据。OpenMap 缺少已验证的服务端授权图层入口，Sable/Aeronautics 缺少已验证的实际作业坐标与执行者保护方案，两组均留在实验配置。

## 验收与取舍

JSON 清单便于审阅并与 Gradle 测试共用，安装脚本会校验官方 CDN 字节。此方式要求准备 Java 21、NeoForge 实例和 Python 3.11 或更新版本。部署及实际兼容性按[验收记录](../testing/INIT-08-acceptance.md)验收。游戏加载、YAWP 绕行防护以及地图授权属于人工验收边界。
