# ADR-010 冻结信号后按窗口结算与配对

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [VAL-01、VAL-02、VAL-03](../../openspec/specs/validation/spec.md) · [领域说明](../domain/validation.md)

## 背景

历史验证需要保留当时实际可见候选，并处理缺失报价、两榜样本数量不等以及未到期窗口。

## 已实现的选择

按行业与信号日冻结，按批次与窗口保存表现和统计。已知零量入场日顺延，缺行记待核验。主比较要求两榜同批完整，先榜内再批次等权。

## 取舍分析

按当前成分反推旧信号会引入事后信息。冻结需要时间积累和持久化成本。完整配对减少候选数量造成的偏差，可能带来样本选择偏差。

## 复审条件

变更交易成本、停牌规则、行业池和窗口前，确认历史版本能否区分，禁止无标记地覆盖旧口径。

## 证据与验证

[ValidationJob.java](../../src/main/java/com/hui/signaldeck/service/impl/ValidationJob.java) · [StrategyValidation.java](../../src/main/java/com/hui/signaldeck/selection/StrategyValidation.java) · [selection-validation.sql](../../doc/sql/selection-validation.sql) · [StrategyValidationTest.java](../../src/test/java/com/hui/signaldeck/selection/StrategyValidationTest.java)

运行 missingDataNeverCountsAsZero 和 pairByIndustryDayInsteadOfPoolingUnequalPickCounts。核对无配对差值为空。
