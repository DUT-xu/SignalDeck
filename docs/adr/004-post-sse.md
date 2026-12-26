# ADR-004 POST SSE 与逐字展示分离

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [AI-02、AI-03](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

个股和板块请求都携带结构化参数，响应可能包含状态、图表、正文和拒答。前端需要独立控制阅读速度。

## 已实现的选择

后端使用 SseEmitter。前端用 fetch 接收 POST 事件流，readAnalysis 处理字符解码、事件边界和终止语义，useTypewriter 处理待显示队列。选股解读先核验证据再输出，个股分析可增量发送。

## 取舍分析

普通 JSON 更容易调试，但要等待完整生成。双向连接适合持续交互，也增加连接管理。当前单向流需要显式应对代理缓冲、断流与回调竞态，取消不保证上游费用归零。

## 复审条件

需要会话复用、双向操作或断点续传时重新评估传输协议。新增事件要同时改后端、类型和解析器。

## 证据与验证

[AnalysisController.java](../../src/main/java/com/hui/signaldeck/ai/AnalysisController.java) · [analysisStream.ts](../../signaldeck-front/src/analysisStream.ts) · [useTypewriter.ts](../../signaldeck-front/src/useTypewriter.ts) · [analysisStream.test.js](../../signaldeck-front/tests/analysisStream.test.js) · [typewriter.test.js](../../signaldeck-front/tests/typewriter.test.js)

拆分中文 UTF-8 字节，核对终止、缺终止、跳过显示和停止后旧事件。
