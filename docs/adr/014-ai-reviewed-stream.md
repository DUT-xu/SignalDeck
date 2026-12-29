# ADR-014 以章节为技术分析交付边界

状态：现行实现，变更 verify-ai-reports。

关联 [AI-09、AI-10](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

直接展示增量后再检查，会在断流或跨包时提前发布不完整结论。

## 已实现的选择

个股按五个标题依次封口，末段等到正常结束。板块解读整篇复核后才展示与缓存，缓存前后同一核验。已审核章节可以保留，失败不发送 done。延续 ADR-004 与 ADR-011 的展示和预算约定。

## 取舍分析

首段等待增加。缓存失效时受原有生成配额约束，只有新结果通过审核才按旧值有条件替换。

## 复审条件

章节协议、用户等待时间要求、共享缓存策略或流式审核方式变化时复审。

## 证据与验证

[VerifiedReport](../../src/main/java/com/hui/signaldeck/ai/VerifiedReport.java) · [规则样本](../../src/test/java/com/hui/signaldeck/ai/ReportSecurityTest.java) · [模拟调用](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)
