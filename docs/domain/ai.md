# AI 洞察

## AI-01 个股技术分析

登录后 POST /api/ai/technical。允许选择目录内 A 股，不限自选。code 配合 focus 使用，支持 overview、volume、levels、risk。服务端通过 TechnicalAgent.promptFor 选择问题。question 只要不是 null（包括空字符串），或 focus 未知，就会返回 unsupported，不应先拉行情。浏览器只读显示预设问题。

日、周、月分别回查 330 个自然日、3 年、8 年，使用前复权数据并跳过 partial。日线缺失停止，周月线和未复权快照允许缺失。指标和图表同源，展示最近 60 根。区分报告 RSI14 与图表可选参数。图例可随十字线变动，报告依据的截止日和指标不随之变化。

## AI-02 板块选股解读

POST /api/selection/explain 接受 runId、code 和 combined。先校验已发布批次及对应候选证据。确定性评分见 [SEL-03](selection.md) 与 [FIN-03](finance.md)。解读只解释证据，无权重排。公共解读缓存键为批次、股票和提示词版本，综合榜使用独立版本。命中仍核验文本，未命中需核验生成结果后再分句发送。不可用时明确降级，保留原评分、风险和计算依据。

## AI-03 流生命周期

两条路径均使用 POST SSE。个股可先收到 status、facts 和 charts，delta 传正文。网络包可能拆分 UTF-8 字符和事件。done 表示服务端正常完成，unsupported、failure、fallback 要分开呈现。无终止事件的断流按不完整处理。打字机只控制显示速度，跳过动画、停止请求、重新分析语义不同。切换标的后旧流不得污染新结果。

## AI-04 用量与内容边界

- Java 注入默认值为账号单并发、滚动一分钟 3 次、上海自然日每账号 30 次、实例每日 500 次、实例并发 4。运行时可被配置覆盖。已准入请求失败也计次。分钟与并发在进程内执行，生成日次数和预算另有本机持久账本。
- 默认模型输出上限 1400 tokens，超时 90 秒，另有流式内容长度保护。输入和输出进行规范化词表匹配，按段累计核验。词表不保证覆盖语义变体。用户取消后不能保证上游费用归零。
- 只传本次分析必要证据，不传登录凭据、个人备注或完整自选列表。对外模型授权、真实成本及跨实例配额另行评估。

## AI-05 凭据隔离

模型与行情密钥通过外部配置或环境变量提供。JAR 只带安全默认值。缺钥不生成。查看 [运行手册](../standards/ai-security.md)、[扫描工具](../../tools/security/check.py) 和 [配置测试](../../src/test/java/com/hui/signaldeck/security/ConfigurationIsolationTest.java)。

## AI-06 请求与成本控制

个股与板块共用 [请求限流](../../src/main/java/com/hui/signaldeck/security/RequestGate.java)。默认每来源每分钟 10 次、每日 100 次，每会话账号每分钟 10 次。命中有效缓存不预留生成预算。新生成预留每日 Token，账号 5 万、实例 100 万。金额控制按显式单价和上限启用。缺用量保守占用，未派发模型的失败释放 Token。账本异常拒绝生成。仅记录内部 ID 和元数据。见 [ADR-011](../adr/011-ai-budget.md)、[用量账本](../../src/main/java/com/hui/signaldeck/ai/AiLedger.java) 和 [账本测试](../../src/test/java/com/hui/signaldeck/ai/AiLedgerTest.java)。

## AI-07 请求和来源

[AiRequests](../../src/main/java/com/hui/signaldeck/ai/AiRequests.java) 只读取最多 4097 字节，超过 4096 字节、重复键、尾随 JSON、额外属性或不符合声明的类型均拒绝。兼容旧客户端 question 为 null。代码仍须通过 A 股目录或冻结候选核对。技术分析剔除证券名称、原始 K 线和未复权快照，快照和图表仍供页面使用。综合解读只传结构化财报事实与固定限制提示。

## AI-08 金融事实

[数值核验](../../src/main/java/com/hui/signaldeck/ai/FactCheck.java) 按当前报告的日、周、月与指标解析阿拉伯数字。先写周期和指标，后写数值。允许原值及至少两位小数的四舍五入，允许价格省略元，成交量和金额可按万、亿换算。相对行业表现用百分点。技术分析不以快照替代收盘。财务数据需报告期结束后且信号日前披露。同行中位数沿用冻结排名中各项可比样本。

[断言核验](../../src/main/java/com/hui/signaldeck/ai/SignalClaims.java) 对支持的句式比较均线、交叉、历史高低点、量能、RSI 与财务方向。交叉要求前期未处于同侧且当前严格穿越。量比大于一支持放量，小于一支持缩量。RSI14 超买下界为 70，超卖上界为 30。条件观察仍检查数值。规则不能证明任意自然语言或保证行情来源本身无误。

个股报告先保留数字指标名与读数之间的分隔，再消除空白。比如 `MA5 43.79` 核对五期均线读数，连写的数字不拆分猜测。前五期均量倍数按同周期指标核对，一次比较多条均线时逐一核验。紧邻周期的“若”“如果”等表示假设，不能免除对价格及单位的检查。见 [正反样本](../../src/test/java/com/hui/signaldeck/ai/ReportSecurityTest.java)。

## AI-09 内容审核

[本地审核](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) 归一化词表并识别敏感信息、注入、交易指令和收益承诺。附加审核器只能否决。默认无审核模型，无外部审核请求。详见 [扩展规范](../engineering/ai.md)。

## AI-10 发布与降级

[分段交付](../../src/main/java/com/hui/signaldeck/ai/VerifiedReport.java) 按核心判断、趋势与动能、量价与关键区间、观察建议、风险与局限的顺序核验。正文最多 6000 个 Java 字符，最后一节等正常停止。数据不符用 fallback 提供标明来源的系统摘要或提示，安全审核失败或结构不完整用 failure。页面保留已放行的内容。选股整篇审核，技术与综合缓存版本分别为 v3 和 finance-v3-p1。命中不消耗生成预算，失效重新生成仍受预算约束，通过后才按原值替换，不改其他版本。

个股某段无法通过事实核验后，系统只根据同批已完成的前复权行情列出日、周、月各自的截止日、收盘及相对 MA20 的位置。缺少日期或收盘就跳过该周期，缺少均线仅显示收盘。摘要不拼接模型原文，不触发重试或扣除额外生成次数。排查时按 [章节与原因分类](../standards/ai-security.md) 定位。

## AI-11 模型调用熔断与异步释放

个股、技术榜与综合榜共用一个模型资源。缓存先复核，通过即可展示。本地生成限制通过后才申请资源，熔断时发送 fallback 并释放选股去重键，不预留 Token、不扣生成次数。已准入的流由会话统一结算和释放，模型调用异常与调度后服务端超时计入故障，用户断连、本地证据不足与审核拒绝不计故障。默认在 60 秒统计窗口内样本至少 5 个、异常超过 50% 时熔断 30 秒，随后允许一次探测。见 [运行说明](../standards/ai-security.md) 和 [模型保护测试](../../src/test/java/com/hui/signaldeck/ai/ModelProtectionTest.java)。

## AI-12 生成入口共享流控

个股分析和选股解读共享每实例默认 10 QPS，包含缓存访问。先执行 AI-06 的来源与账号入口检查，再检查分组额度。超限返回 SSE failure，禁止缓存，不查询候选数据或预留 Token，不打断已经建立的流。通过后仍执行原有缓存复核、生成额度和 AI-11。 见 [MVC 测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) 与 [规则测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowTest.java)。

## AI-13 结构化模型入参和脱敏拒绝日志

[输入检查](../../src/main/java/com/hui/signaldeck/ai/ModelInput.java) 只对后端生成的白名单数值做隐私匹配隔离。成交额或成交量可能与手机号、长号码同形。个股核对数值类型、有限性、量额符号与日期，选股核对固定指标、单位和受控说明。预设与其他文本仍做隐私检查，敏感词、危险指令、输入预算及附加审核器使用原始模型载荷。输出和缓存继续全量复核。

[拒绝原因](../../src/main/java/com/hui/signaldeck/ai/InputFailure.java) 只允许固定分类，见 [排查说明](../standards/ai-security.md) 和 [输入回归测试](../../src/test/java/com/hui/signaldeck/ai/ModelInputTest.java)。

**核对入口** [请求与流](../../src/main/java/com/hui/signaldeck/ai/AnalysisController.java) · [技术事实](../../src/main/java/com/hui/signaldeck/ai/TechnicalFacts.java) · [配额](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) · [选股解读](../../src/main/java/com/hui/signaldeck/ai/SelectionController.java) · [证据核验](../../src/main/java/com/hui/signaldeck/ai/SelectionNarrative.java) · [后端模拟测试](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java) · [分片测试](../../signaldeck-front/tests/analysisStream.test.js) · [打字机测试](../../signaldeck-front/tests/typewriter.test.js)。
