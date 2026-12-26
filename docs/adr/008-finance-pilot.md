# ADR-008 技术与财报按 75% 和 25% 试运行

状态：试运行，事后整理。原始决策日期和讨论过程未核实。

关联 [FIN-01、FIN-02、FIN-03](../../openspec/specs/finance/spec.md) · [领域说明](../domain/finance.md) · [SEL-04](../../openspec/specs/selection/spec.md) · [领域说明](../domain/selection.md)

## 背景

已有技术榜提供对照，需要在同一信号批次上观察财报指标改变了哪些入选结果。

## 已实现的选择

保留原技术榜，V2-finance-pilot 从全量技术有效样本按财报覆盖和行业适用性决定是否重排。技术分乘 0.75 后直接加满分 2.5 的财报项。当前比例为实验设定，原始选择该比例的统计依据尚未核实。

## 取舍分析

独立版本便于配对和回退。只对原前五重排会漏掉新入选者。共同报告期和同行排名提高可比性，但有披露滞后、缺口和行业限制。一次排名变化不能证明收益改善。

## 复审条件

调整权重前核对财报分上限、技术详情保留下界、覆盖率、历史可比性、页面标识和解释版本。默认策略切换前另定样本外评价标准。

## 证据与验证

[FinancialRanking.java](../../src/main/java/com/hui/signaldeck/selection/FinancialRanking.java) · [FinancialFacts.java](../../src/main/java/com/hui/signaldeck/selection/FinancialFacts.java) · [IndustrySelection.java](../../src/main/java/com/hui/signaldeck/service/impl/IndustrySelection.java) · [AI选股财报排名对比.md](../../doc/AI选股财报排名对比.md) · [FinancialFactsTest.java](../../src/test/java/com/hui/signaldeck/selection/FinancialFactsTest.java)

以技术 8、已加权财报 1.5 复算 7.5。检查 89/100 与 90/100 的边界以及财报同日披露的排除。
