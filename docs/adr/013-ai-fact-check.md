# ADR-013 按当前证据核对可识别的金融断言

状态：现行实现，变更 verify-ai-reports。

关联 [AI-08](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

整篇数字集合无法判断指标互换，单点数据不能确认交叉。

## 已实现的选择

按报告的周期和指标绑定单位、方向和允许精度。以前一根结束的同源历史复算先前指标。综合解读与页面使用同一批次的可比中位数，校验披露时点，原有评分不变。

## 取舍分析

只支持有限句法，未识别的数值会降级。无数字的定性判断仍可能出错。前一周期复算增加一次本地计算，不补拉历史。

## 复审条件

扩展财报字段、引入新周期或需要逐条事实引用时，先增加正反样本，评估结构化输出。

## 证据与验证

[FactCheck](../../src/main/java/com/hui/signaldeck/ai/FactCheck.java) · [规则样本](../../src/test/java/com/hui/signaldeck/ai/ReportSecurityTest.java) · [模拟调用](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)
