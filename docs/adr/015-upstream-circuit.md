# ADR-015 按上游业务资源独立熔断

状态：现行实现，2026-12-27 变更 protect-upstream-calls。

关联 [AI-11](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md) · [MKT-05](../../openspec/specs/market/spec.md) · [领域说明](../domain/market.md) · [NEWS-04](../../openspec/specs/news/spec.md) · [领域说明](../domain/news.md)

## 背景

用户访问频率和预算都正常时，连续的外部服务异常仍可能占满并发许可。流式生成在控制器返回后继续运行，必须跟踪到会话终态。

## 已实现的选择

使用 Sentinel Core 原生异步入口与异常比例规则。三类模型生成共用一个资源。同花顺分快照、历史、参考、财报、资讯五个资源。资源名称固定，监控异常使用统一占位信息。保留 ADR-002 的数据时效、ADR-011 的账本和 ADR-014 的流式交付边界。熔断判断在 AI 本地频率检查后、预算预留前执行。行情仍先检查权限、冷却与并发许可。

## 取舍分析

规则和计数由单个 JVM 管理。使用固定资源名可以控制内存和日志范围，但同一资源内的接口会相互影响。已获准的请求如果在本地终止，Sentinel 仍收到一次无异常退出，可能降低统计异常比例或结束半开探测。熔断比例不能用作实际供应商错误率。服务端超时和用户断开按不同原因处理。

## 复审条件

多实例共享额度、单项流量分化、需要跨进程动态规则或需要按实际出站请求精确统计时复审。阈值与关闭方法见[运行说明](../standards/ai-security.md)。

## 证据与验证

[保护入口](../../src/main/java/com/hui/signaldeck/integration/UpstreamGuard.java) · [半开恢复](../../src/test/java/com/hui/signaldeck/integration/UpstreamGuardTest.java) · [模型流](../../src/test/java/com/hui/signaldeck/ai/ModelProtectionTest.java) · [同花顺隔离](../../src/test/java/com/hui/signaldeck/integration/fuyao/FuyaoProtectionTest.java) · [Sentinel 熔断说明](https://sentinelguard.io/zh-cn/docs/circuit-breaking.html)
