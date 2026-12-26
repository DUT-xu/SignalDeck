# 财报与同行比较 · V2-finance-pilot

## FIN-01 冻结可用信息

输入为同一 runId 的全部技术有效样本。按信号日所在月份选统一报告期，1 至 4 月用上年三季度，5 至 8 月用当年一季度，9 至 10 月用当年半年报，11 至 12 月用当年三季度。该逻辑不自动选最新年报。

当期利润表、上年同期利润表、当期现金流量表按完整股票代码和期末日校验，每行必须满足期末日 < 披露日 < 信号日。取三行披露日最大值展示。指标另验报告期与代码。例：12 月 18 日的信号不能使用 12 月 18 日披露的三季报。快照按代码和报告期复用，无法据此证明供应商保留了所有历史修订版本。

## FIN-02 可比性

| 项目 | 权重上限 | 口径 |
|---|---:|---|
| 营收同比 | 0.4 | 同期营收基数须为正，优先使用指标，否则按利润表同比计算 |
| 归母净利润同比 | 0.5 | 用归母口径，同期基数非正时不计同比，扭亏单独标注 |
| 扣非加权 ROE | 0.7 | 使用 index_deduct_weighted_avg_roe |
| 经营现金流 / 净利润 | 0.6 | 分母为净利润，须大于 max(1, 营收绝对值 × 0.001) |
| 资产负债率 | 0.3 | 取负值后排序，越低得分越高 |

逐项只在可比同行中计算，包含自身。得分 = 权重 × (低于本值的数量 + (同值数量 − 1) / 2) / (可比数量 − 1)。本项缺失或可比数量少于 2 时本项不加分，其余权重不重分。四家数值为 1、2、2、3 时，两家 2 各得该项满分的一半。保留不可比原因，零得分不等于财务值为零。

## FIN-03 综合榜准入

- 行业名匹配银行、证券、保险、金融或券商时返回 FINANCIAL_SECTOR。其余要求财报对象至少 10 份，且份数 / 技术有效样本数 ≥ 90%。不足为 LOW_COVERAGE。此处按财报对象计数，个别不可比字段与整份缺失分开处理。
- COMBINED 使用 0.75 × 技术原始分 + 财报各项之和。例：技术 8 分、财报 1.5 分，综合 7.5 分。缺整份财报不进入综合排名。同分按原技术名次。保留技术风险过滤，原始综合分 ≥ 7，最多 5 只。不能只从 V1 的 5 只候选重排。
- 示例：100 只技术有效样本，89 份有效财报回退技术榜，90 份才满足比例条件。原技术批次保持独立。

## FIN-04 读取与生成

工作日 17 时 30 分可同步配置行业当日已发布的榜单。/api/selection/boards/{board}/combined/{id} 的 GET 读取状态，POST 可申请生成。前端仅在选中综合模式且状态为 COMBINED 时展示综合候选。待同步、生成中、未达标和不可用应说明原因，继续显示技术榜。

**核对入口** [解析](../../src/main/java/com/hui/signaldeck/selection/FinancialFacts.java) · [同行排名](../../src/main/java/com/hui/signaldeck/selection/FinancialRanking.java) · [快照与调度](../../src/main/java/com/hui/signaldeck/selection/FinancialPilot.java) · [异步生成](../../src/main/java/com/hui/signaldeck/selection/CombinedSelection.java) · [页面](../../signaldeck-front/src/IndustrySelection.vue) · [披露日与亏损测试](../../src/test/java/com/hui/signaldeck/selection/FinancialFactsTest.java) · [财报摘要测试](../../signaldeck-front/tests/financialSummary.test.js)。
