# ADR-016 按业务组限制单实例入口 QPS

状态：现行实现，2026-12-27 变更 protect-request-traffic。

关联 [AUTH-04](../../openspec/specs/account/spec.md) · [领域说明](../domain/account.md) · [AI-12](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md) · [MKT-06](../../openspec/specs/market/spec.md) · [领域说明](../domain/market.md) · [NEWS-05](../../openspec/specs/news/spec.md) · [领域说明](../domain/news.md)

## 背景

原有来源和账号额度限制单个调用方的请求。多个来源同时访问时，在上游服务仍然健康的情况下，短时请求也可能占满应用处理能力。

## 已实现的选择

在 MVC 已识别路由、RequestGate 已放行后，按注册、登录、AI、行情、资讯五组检查 Sentinel QPS。没有账号或查询参数进入资源名。只计首次请求，准入后立即释放入口资源。超限沿用 JSON、SSE 或图片各自的客户端约定。ADR-011 的预算和 ADR-015 的熔断继续独立执行。

## 取舍分析

先检查来源可以避免已超出原有限额的请求挤占共享额度。组限流拒绝时，原有来源或账号的本次入口尝试仍已计数。共享组只能限制实例流量，组内调用方仍可能互相影响。QPS 使用 Sentinel 的采样统计，不能作为精确费用计数或并发上限。阈值是首版运行参数，需要按实例容量和高峰请求复核。

## 复审条件

路由重命名、新增入口、资讯封面挤占正文额度、多实例总量控制或接入动态规则中心时复审。FlowRuleManager 按 JVM 整表更新，当前约定五个资源名由应用独占。开关、参数和回退见[运行说明](../standards/ai-security.md)。

## 证据与验证

[入口实现](../../src/main/java/com/hui/signaldeck/security/RequestFlow.java) · [规则测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowTest.java) · [MVC 契约测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) · [Sentinel 流量控制](https://sentinelguard.io/zh-cn/docs/flow-control.html)
