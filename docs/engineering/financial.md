# 金融数据计算与版本验证

新增字段或调整评分时先填 [指标口径单](templates/metric.md)。公式定义回到 [SEL-03](../domain/selection.md)、[FIN-02](../domain/finance.md) 和 [VAL-02](../domain/validation.md)。下文给出跨模块复算步骤。

## 已有指标的填表示例

| 项目 | 近 20 日行业超额 |
|---|---|
| 身份 | 完整个股代码、对应行业目录、共同信号日与技术版本 |
| 输入 | [生成器](../../src/main/java/com/hui/signaldeck/service/impl/IndustrySelection.java) 对齐 61 个交易日，个股前复权，基准为同行业指数 |
| 计算 | 升序下标 60 对 40，分别求 (末收 / 初收 − 1) × 100，个股减行业 |
| 缺口 | 行业基准不全不生成，个股无效进入待核验。禁止对齐到另一个交易日 |
| 单位 | 个股和行业涨跌幅用百分数，差值用百分点。保留原值排序，展示时舍入 |
| 例子 | 个股从 100 到 98，行业从 100 到 95。超额 +3 个百分点，相对强度 1.625 分。解读仍应说明股价下跌 |
| 易混点 | [历史结算](../../src/main/java/com/hui/signaldeck/selection/StrategyValidation.java) 以入场开盘为起点，不能直接复用回看指标 |

## 修改权重前的联动检查

[技术分](../../src/main/java/com/hui/signaldeck/selection/SelectionScore.java) 上限为 10。[财报分](../../src/main/java/com/hui/signaldeck/selection/FinancialRanking.java) 已应用各项权重。若总分为 a × 技术分 + 财报分，且 a 为正，目标分为 T，财报项合计上限为 F，则理论上可达标的最低技术分为 max(0, (T − F) / a)。大于 10 时目标不可达。

- 现行 T = 7、F = 2.5、a = 0.75，得到 6。技术 8 分、财报 1.5 分的总分为 7.5。无需再把 1.5 乘以 25%。
- 若只为试算把 F 设成 3.5、a 设成 0.65，结果约为 5.385。继续仅保存技术分 ≥ 6 的明细就可能遗漏新候选。该例没有修改现有权重。
- 先核对详情 K 线、评分名称、证据校验、提示词版本与历史批次，再决定是否发布。按相同信号日、同行业、同窗口比较，记录配对数和缺口，不能用当日名次变化证明收益改善。

## 可复用边界样本

| 输入 | 预期 | 对照 |
|---|---|---|
| 评分 6.999，显示 7.00 | 按原值未入选 | SEL-04 |
| 偏离恰好 15%，回撤恰好 15% | 回撤触发过滤，偏离本身未越过过滤线 | SEL-04 |
| 信号日与披露日相同 | 排除当日新披露信息 | FIN-01 |
| 同行值 1、2、2、3，项目满分 0.4 | 两个 2 各得 0.2 | FIN-02 |
| 两批技术榜 1 只与 5 只，均值 6% 与 0% | 配对批次均值 3%，普通样本均值 1% | VAL-03 |

复用 [技术榜测试](../../src/test/java/com/hui/signaldeck/service/impl/IndustrySelectionTest.java)、[财报解析测试](../../src/test/java/com/hui/signaldeck/selection/FinancialFactsTest.java) 和 [结算测试](../../src/test/java/com/hui/signaldeck/selection/StrategyValidationTest.java)。新增边界样本要单独断言。
