# ADR-011 模型调用前预留用量与本地审计

状态：现行实现，适用单实例。变更 secure-model-access，补充 ADR-003 与 ADR-004。

关联 [AI-04、AI-05、AI-06](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md) · [AUTH-03](../../openspec/specs/account/spec.md) · [领域说明](../domain/account.md)

## 背景

公共解读命中只需验证和读取。生成会产生第三方费用，流中断时可能拿不到最终用量。仅在回调时累计，无法约束同时进行的生成或重启期间的消耗。

## 已实现的选择

MVC 在参数解析前限制请求。生成准入沿用账号和并发限制，采用独立的嵌入式 H2 文件预留当日次数、Token 和可选的估算费用。独占连接与同步方法串行化检查和记账。写入后才允许调度。异步回调按请求标识将 RESERVED 更新为终态，未取得有效用量时保守计费。日志及表不保存凭据、问题或模型答案。

## 取舍分析

纯内存成本低但重启丢失。共享数据库适合水平扩容，当前需要为既有实例准备生产迁移。复用现有 H2 驱动能隔离业务表，在单机实现持久化，代价是部署需固定工作目录并保留写权限，文件不可跨节点协调。未结算请求占用预算可能提前拒绝生成。应用估算受分词、输出、计价变动影响。

## 复审条件

准备多实例部署、改变模型上下文、开启推理、改价或账本写入耗时显著增长时复审。扩容前迁移到共享持久存储，按日和用户原子预留，保留未结算占用并复核代理来源配置。

## 证据与验证

[请求入口](../../src/main/java/com/hui/signaldeck/security/RequestGate.java) · [用量账本](../../src/main/java/com/hui/signaldeck/ai/AiLedger.java) · [注册与请求测试](../../src/test/java/com/hui/signaldeck/security/RequestGateTest.java) · [预算测试](../../src/test/java/com/hui/signaldeck/ai/AiLedgerTest.java) · [运行说明](../standards/ai-security.md)

并发抢占、上海跨日、重启、取消、缓存命中及模拟供应商回报由隔离测试覆盖。
