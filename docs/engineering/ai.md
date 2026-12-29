# AI Agent 与流式输出开发

先填 [模型任务模板](templates/agent.md)。对照 [AI-01 至 AI-13](../domain/ai.md) 明确需要的事实、用户可控字段、预算和失败降级。

新增模型字段时同步 [ModelInput](../../src/main/java/com/hui/signaldeck/ai/ModelInput.java) 的来源、类型和单位约束与 [对照测试](../../src/test/java/com/hui/signaldeck/ai/ModelInputTest.java)。只有已验证的数值可在隐私检测副本中替换。禁止对输入原文做全局数字清洗，禁止用检测副本计费或派发。

新增生成接口时核对 [入口组](../../src/main/java/com/hui/signaldeck/security/RequestFlow.java)，保持超限时的 SSE 终态。新增模型生成复用 AnalysisController 的 launch 和 Session。合格缓存先于生成准入，熔断检查先于预算预留。流式入口必须在终态释放，区分模型失败、超时、断连和审核拒绝。参照 [模拟测试](../../src/test/java/com/hui/signaldeck/ai/ModelProtectionTest.java) 检查出站次数、账本及去重释放。

## 两条已有路径

| 环节 | 个股技术分析 | 选股解读 |
|---|---|---|
| 请求 | code、focus。自由 question 非 null 拒绝 | runId、code、combined，校验证据归属 |
| 事实 | [TechnicalFacts](../../src/main/java/com/hui/signaldeck/ai/TechnicalFacts.java) 处理完成周期和快照 | [SelectionNarrative](../../src/main/java/com/hui/signaldeck/ai/SelectionNarrative.java) 提取冻结指标 |
| 生成 | [TechnicalAgent](../../src/main/java/com/hui/signaldeck/ai/TechnicalAgent.java) 定义预设与模型接口 | 同一接口族按技术或综合证据调用不同方法 |
| 输出 | 核对状态、事实与图表，逐段通过内容检查 | 缓存命中重新验证，未命中核验整段后分句发送 |
| 失败 | 区分输入不支持、中断和生成失败 | 说明解读不可用，保留确定性评分和风险 |

## 事件契约

[发送端](../../src/main/java/com/hui/signaldeck/ai/AnalysisController.java) 与 [解析端](../../signaldeck-front/src/analysisStream.ts) 配套修改。每事件以空行结束。status 为文本，facts、charts 与 delta 按 JSON 解码，delta 是带引号的 JSON 字符串。下例可作为协议样本。

```text
event: delta
data: "量能持平"

event: done
data: 完成

```

- 每次请求建立独立取消句柄。收到 done 才通知打字机 finish，待队列排空后再显示完成。skip 清空显示积压并立即显示后续片段，stop 需同时处理网络与队列。组件卸载后不得写回。
- unsupported、failure、fallback 为独立终止状态。无终止事件直接断开应显示未完整生成。重试时清空旧报告、引用和定时器。不要把技术解释降级消息写为成功缓存。
- 遵循 [ADR-011](../adr/011-ai-budget.md)。新入口在处理方法上标注 RequestGate.Guard，缓存核验后再走 [AnalysisPolicy](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) 与 AiLedger 预留，终止时只结算一次。分钟和并发限额为进程内控制，日生成量另有持久化。
- 模型入参按字段白名单构建。不得转发自由指令、凭据、个人备注或原始请求全量内容。新增财报字段先验证日期、分母和单位，再更新允许出现的数值与文本校验。跨片段的敏感词须由流式检查覆盖。
- 本地对照 [AnalysisTest](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)、[分片测试](../../signaldeck-front/tests/analysisStream.test.js) 和 [展示测试](../../signaldeck-front/tests/typewriter.test.js)。离线样本覆盖字节拆分和缺终止。真实模型质量、计费和反向代理缓冲须另外核验。

## 审核扩展与回归

- [输入与审核](../adr/012-ai-review.md) 规定只传最少证据。新模型任务先明确允许的字段，不能直接序列化第三方响应。两个生成入口均有 4096 字节上限。
- [事实核验](../adr/013-ai-fact-check.md) 要求新增指标同时更新展示精度、可用周期和单位，并添加指标互换、缺失和符号反例。禁止用结果全文数字集合放行。
- [交付边界](../adr/014-ai-reviewed-stream.md) 规定只能提交完整且审核通过的章节。前端收到 fallback 或 failure 时立即展示已审核队列，保留图表，不进入完成状态。
- [ContentReviewer](../../src/main/java/com/hui/signaldeck/ai/ContentReviewer.java) 是同步否决接口。按 INPUT、TECHNICAL_SECTION、SELECTION_REPORT 三种场景接收文本。无实现时只跑本地规则。有实现时每个实现都须放行，异常按拒绝处理。不要在回调中保存原文或执行无超时的网络请求。新增远端接入须另行设计预算、超时、取消和数据授权。
- 分类词库位于 [资源目录](../../src/main/resources/ai-security)，每行一条，随应用发布。更新前运行 [规则样本](../../src/test/java/com/hui/signaldeck/ai/ReportSecurityTest.java)，并验证常用预设没有被误拦。参考 [OWASP 提示词注入防护指南](https://cheatsheetseries.owasp.org/cheatsheets/LLM_Prompt_Injection_Prevention_Cheat_Sheet.html)。
