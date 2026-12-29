# ADR-012 限制模型输入与可选审核器权限

状态：现行实现，变更 verify-ai-reports。

关联 [AI-07、AI-09、AI-13](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

两个生成入口都可能收到绕过前端的 JSON。行情名称与财报备注来自其他数据源，不能授权它们改变任务。

## 已实现的选择

使用限定字节数的 JSON 读取器，校验字段类型和重复键。保留服务端预设，按字段筛选证据。内置分类词库与运行期补充词共同工作。ContentReviewer 接口只允许否决，不提供替换文本、读取会话或调用工具的能力。没有默认实现。

变更 validate-structured-ai-input 将经过类型和字段校验的行情数值与文本分开做隐私识别。附加审核器仍接收完整模型输入。拒绝时只记录固定业务、阶段和原因。

## 取舍分析

本地规则对隐喻、同音改写等语义变体能力有限。外部审核可能增加延时、成本与对外披露，暂不启用。

## 复审条件

引入自由问答、外部文章、工具调用或外部审核前，评审出站字段、预算、超时与隐私授权。

## 证据与验证

[AnalysisPolicy](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) · [规则样本](../../src/test/java/com/hui/signaldeck/ai/ReportSecurityTest.java) · [模拟调用](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)
