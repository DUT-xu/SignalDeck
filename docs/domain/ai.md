# AI 洞察

## AI-01 个股技术分析

登录后 POST /api/ai/technical。允许选择目录内 A 股，不限自选。code 配合 focus 使用，支持 overview、volume、levels、risk。服务端通过 TechnicalAgent.promptFor 选择问题。question 只要不是 null（包括空字符串），或 focus 未知，就会 返回 unsupported，不应先拉行情。浏览器只读显示预设问题。

日、周、月分别回查 330 个自然日、3 年、8 年，使用前复权数据并跳过 partial。日线缺失停止，周月线和未复权快照允许缺失。指标和图表同源，展示最近 60 根。区分报告 RSI14 与图表可选参数。图例可随十字线变动，报告依据的截止日和指标不随之变化。

## AI-02 板块选股解读

POST /api/selection/explain 接受 runId、code 和 combined。先校验已发布批次及对应候选证据。确定性评分见 [SEL-03](selection.md) 与 [FIN-03](finance.md)。解读只解释证据，无权重排。公共解读缓存键为批次、股票和提示词版本，综合榜使用独立版本。命中仍核验文本，未命中需核验生成结果后再分句发送。不可用时明确降级，保留原评分、风险和计算依据。

## AI-03 流生命周期

两条路径均使用 POST SSE。个股可先收到 status、facts 和 charts，delta 传正文。网络包可能拆分 UTF-8 字符和事件。done 表示服务端正常完成，unsupported、failure、fallback 要分开呈现。无终止事件的断流按不完整处理。打字机只控制显示速度，跳过动画、停止请求、重新分析语义不同。切换标的后旧流不得污染新结果。

## AI-04 用量与内容边界

- Java 注入默认值为账号单并发、滚动一分钟 3 次、上海自然日每账号 30 次、实例每日 500 次、实例并发 4。运行时可被配置覆盖。已准入请求失败也计次。进程重启或多实例下没有共享总账。
- 默认模型输出上限 1400 tokens，超时 90 秒，另有流式内容长度保护。输入和输出进行规范化词表匹配，分片间保留尾部检查。词表不保证覆盖语义变体。用户取消后不能保证上游费用归零。
- 只传本次分析必要证据，不传登录凭据、个人备注或完整自选列表。对外模型授权、真实成本及跨实例配额另行评估。

**核对入口** [请求与流](../../src/main/java/com/hui/signaldeck/ai/AnalysisController.java) · [技术事实](../../src/main/java/com/hui/signaldeck/ai/TechnicalFacts.java) · [配额](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) · [选股解读](../../src/main/java/com/hui/signaldeck/ai/SelectionController.java) · [证据核验](../../src/main/java/com/hui/signaldeck/ai/SelectionNarrative.java) · [后端模拟测试](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java) · [分片测试](../../signaldeck-front/tests/analysisStream.test.js) · [打字机测试](../../signaldeck-front/tests/typewriter.test.js)。
