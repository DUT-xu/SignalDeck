# ADR-006 评分与模型解读分离

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [SEL-03、SEL-04](../../openspec/specs/selection/spec.md) · [领域说明](../domain/selection.md) · [AI-02](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

相同批次需要可重算分数、可解释排序和可验证的风险过滤。

## 已实现的选择

SelectionScore 计算五项技术分。IndustrySelection 对原始值排序和过滤。SelectionNarrative 依据冻结事实核对文字。模型服务故障不应阻止查看已发布的分项。

## 取舍分析

让模型直接给分难以对照重算。固定公式便于定位差异，但参数依赖样本选择，稳定复算不代表有预测能力。

## 复审条件

改变窗口、分母、阈值或同分顺序时，先对照新旧批次并评估版本、详情可用范围和解读缓存。只改单条解释也要检查提示词版本。

## 证据与验证

[SelectionScore.java](../../src/main/java/com/hui/signaldeck/selection/SelectionScore.java) · [IndustrySelection.java](../../src/main/java/com/hui/signaldeck/service/impl/IndustrySelection.java) · [SelectionNarrative.java](../../src/main/java/com/hui/signaldeck/ai/SelectionNarrative.java) · [IndustrySelectionTest.java](../../src/test/java/com/hui/signaldeck/service/impl/IndustrySelectionTest.java)

固定 61 根已对齐日线重算。检查原始分与展示舍入的差别，验证风险过滤后名次允许跳号。
