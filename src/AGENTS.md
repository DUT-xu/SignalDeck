# Java 后端约定

结合 [项目总规范](../AGENTS.md) 与 [架构图](../docs/architecture.md) 使用。生产代码在 main/java/com/hui/signaldeck，测试位于 test/java 的对应包。

- 以根目录 pom.xml 为准，使用 Java 17 和 Maven Wrapper。复用现有 Spring Bean、领域对象、Mapper 与错误码。
- controller 处理协议和参数，service/impl 编排调用，selection 放确定性计算和策略规则，integration/fuyao 隔离供应商字段，ai 负责输入、流式输出和证据核验。遵循已有模块边界，不为小修移动类。
- 新增受保护入口核对 @AuthCheck 与角色。用户归属取服务端会话，查询和写入均带用户边界。普通响应复用 BaseResponse 与业务异常，SSE 单独约定终止事件和资源释放。
- 持久层优先 MyBatis-Flex，复杂 SQL 沿用 Mapper 的参数绑定。写操作说明事务、唯一性和重复提交语义。新增表或索引在 doc/sql 提供可审阅脚本，说明新库、增量、回滚及已有数据影响。
- 上游调用明确超时、分页或分批上限、配额和失败策略。缓存写清键、容量、有效期、失效条件和用户隔离。避免跨用户共享私有结果。调度明确上海时区、重复执行和多实例边界。
- 修改计算规则时列出单位、数据截止日、舍入点、阈值等号方向、空值和版本。用固定时钟与样本覆盖边界，复算历史前先确认原批次保留策略。
- 自测从 [验证清单](../docs/standards/verification.md) 选择。涉及 Spring 上下文时先确认测试数据源、配置和定时任务隔离。
