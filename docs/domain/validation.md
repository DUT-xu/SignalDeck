# 策略历史验证

## VAL-01 冻结

按行业和信号交易日留档。上海时间工作日 16 时 10 分、19 时 10 分、22 时 10 分调度，仍需交易日历确认。validation-boards 为空时停止，包括历史结算。先留存技术榜与全量技术有效样本，当日满足条件时补齐综合榜。没有综合榜只能统计技术表现。后续刷新不改写已冻结的信号。可补算已留档的到期窗口，不用今天的成分倒推未留档的历史推荐。

## VAL-02 结算

- 信号日之后的首个有效交易日开盘模拟入场。明确零成交量的入场日顺延。入场日算第 1 日，第 1、5、10、20、60 个交易日收盘分别结算。
- 价格取同次前复权序列。收益 = (退出收盘 / 入场开盘 − 1) × 100。行业及沪深 300 从相同入场日开盘算到相同退出日收盘。超额分别相减。回撤从入场价开始跟踪收盘峰值，按最大跌幅正值记录。
- 例：开盘 100，第 1 日收盘 105，同期行业上涨 2%，行业超额为 3 个百分点。若行业基准缺失，不能将 5% 当作超额。
- 尚未到期与到期但缺行、异常价量、持有中零量、缺基准分开处理。缺失留在 pending，不填零。观察达到 80 个交易日后缺口保留，停止自动补查。

## VAL-03 两种统计

groups.v1 和 groups.v2 各按已核验入选样本等权。主对照 pairedV1 和 pairedV2 要求同一行业同一信号日两榜均有候选且双方候选结果完整。先对每榜在该批次内取均值，再对配对批次等权。两批候选数为 1 和 5 时，主对照仍各占一半。差值方向为 V2 减 V1，回撤差为负代表回撤减小。无配对返回空。正收益和跑赢基准都要求严格大于零。

GET /api/selection/validation/statistics 按信号日闭区间查询，跨度不超过一年，可省略行业，默认窗口 20 日。GET /api/selection/validation/batches/{board}/{day} 读取单批次，window 为空时显示待结算。统计按窗口分开。重复入选会产生重叠样本，均值不等于复投净值。未模拟交易成本、涨跌停成交约束和盘中路径。历史比较要同时报告行业池、批次数、配对数和缺失数。

**核对入口** [调度](../../src/main/java/com/hui/signaldeck/service/impl/ValidationJob.java) · [结算及配对](../../src/main/java/com/hui/signaldeck/selection/StrategyValidation.java) · [只读 API](../../src/main/java/com/hui/signaldeck/selection/ValidationController.java) · [结算与配对用例](../../src/test/java/com/hui/signaldeck/selection/StrategyValidationTest.java) · [页面测试](../../signaldeck-front/tests/validation.test.js)。
