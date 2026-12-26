# AI Agent 与流式输出开发

先填 [模型任务模板](templates/agent.md)。对照 [AI-01 至 AI-04](../domain/ai.md) 明确需要的事实、用户可控字段和失败降级。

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
- [AnalysisPolicy](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) 的额度为进程内限制。设计新路径时注明缓存命中何时核验、何时占生成额度、如何在异常和超时时释放并发名额，避免重复释放或泄漏。
- 模型入参按字段白名单构建。不得转发自由指令、凭据、个人备注或原始请求全量内容。新增财报字段先验证日期、分母和单位，再更新允许出现的数值与文本校验。跨片段的敏感词须由流式检查覆盖。
- 本地对照 [AnalysisTest](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)、[分片测试](../../signaldeck-front/tests/analysisStream.test.js) 和 [展示测试](../../signaldeck-front/tests/typewriter.test.js)。离线样本覆盖字节拆分和缺终止。真实模型质量、计费和反向代理缓冲须另外核验。
