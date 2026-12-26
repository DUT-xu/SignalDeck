# ADR-007 持久化发布批次与公共解读

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [SEL-01、SEL-02](../../openspec/specs/selection/spec.md) · [领域说明](../domain/selection.md) · [AI-02](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

刷新和重试可能反复请求同一行业。生成中的目标日、旧榜日期和模型解释不一定同时变化。

## 已实现的选择

selection_run 使用唯一发布键，selection_result 按批次与代码记录，selection_explanation 细分提示词版本。读取候选详情和解读均绑定 runId。旧榜可在新批次不可用时展示，保留实际日期。

## 取舍分析

只用进程缓存会在重启后丢失当时的结果。持久化便于追溯，但增加存储、历史 JSON 兼容及版本升级成本。数据库唯一约束无法消除写入前的重复上游请求。

## 复审条件

策略升级、历史清理或增加调度实例时，先检查版本冲突、引用中的 runId、公开字段和上游费用。

## 证据与验证

[selection.sql](../../doc/sql/selection.sql) · [SelectionMapper.java](../../src/main/java/com/hui/signaldeck/mapper/SelectionMapper.java) · [SelectionController.java](../../src/main/java/com/hui/signaldeck/ai/SelectionController.java) · [IndustrySelectionTest.java](../../src/test/java/com/hui/signaldeck/service/impl/IndustrySelectionTest.java)

用 publishAndReload 及页面时间状态测试确认重读同批次与旧榜展示。
