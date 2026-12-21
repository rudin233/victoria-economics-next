# ADR 架构决策记录

本目录记录重要架构决定，避免重复完整总体设计。当前已确认的 ARCH-01～31 以 [总体设计 V2.0 第 8.5 节](../design/VE-Server-Design-v2.0.md) 为索引。不要为了填满目录而虚构历史 ADR。

未来改变线程、事务、依赖或部署方式时新增 ADR，保留历史记录。业务规则变更同时更新对应设计文件。

## 已记录的决定

| 编号 | 决定 | 状态 |
|---|---|---|
| ADR-001 | [Gradle 三模块构建与单 JAR 发布](0001-gradle-multi-project.md) | Accepted |
| ADR-002 | [自动化测试与持续集成](0002-automated-testing-and-ci.md) | Accepted |
| ADR-003 | [SQLite 连接、事务及开发期 Schema](0003-sqlite-persistence.md) | Accepted |
| ADR-004 | [第三方模组、整合包与探针边界](0004-third-party-integration.md) | Accepted |
| ADR-005 | [公共经济时间、边界屏障与恢复](0005-economic-time.md) | Accepted |
| ADR-006 | [实用型玩家物品转换](0006-practical-item-conversion.md) | Accepted |
| ADR-007 | [统一商品身份与直接交割边界](0007-unified-goods-identity.md) | Accepted（方向已批，协议待审） |
| ADR-008 | [原型 0.1 的隔离与事务边界](0008-prototype-economic-loop.md) | 负责人确认 0.1 实机通过 |
| ADR-009 | [综合原型的隔离、安装与结算](0009-integrated-prototype.md) | 限本地试验，实机待验 |
| 原型补充 | [综合原型隔离、物品与城市保护](prototype-commercial.md) | 0.18～0.22 本地试验，实机待验 |

## 模板（复制后编号）

```markdown
# ADR-NNN：决策标题

- 状态：Proposed / Accepted / Superseded / Rejected
- 日期：YYYY-MM-DD
- 关联：ARCH 编号、相关设计文档、阶段或提交

## 背景
要解决什么问题？约束是什么？

## 决策
采用什么方案？边界和不变量是什么？

## 替代方案
考虑过什么？为何未选？

## 后果与取舍
收益、代价、风险及迁移影响。

## 验收
实际证据、待验证项目、负责人确认情况。

## 后续
如替换旧 ADR，列出对应编号。
```

Accepted 表示决定获批准，不代表实现及测试完成；必须将两者区分。未批准方案保持 Proposed。
