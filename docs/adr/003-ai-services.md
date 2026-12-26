# ADR-003 通过 LangChain4j AI Services 固定分析输入

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [AI-01、AI-04](../../openspec/specs/ai/spec.md) · [领域说明](../domain/ai.md)

## 背景

个股技术分析与选股解释有不同证据范围，均需限制自由输入和每次调用的用量。

## 已实现的选择

TechnicalAgent 定义预设方向和不同的流式接口，使用 AiServices 构建。Java 计算事实，AnalysisController 协调准入和终止，AnalysisPolicy 处理额度和词表。模型接收本次必要证据。

## 取舍分析

声明式接口集中描述输入输出，便于接入模拟模型。直接维护模型 HTTP 协议可获得更细粒度控制，但需自行管理响应映射和回调。当前词表和进程配额仍有覆盖边界。

## 复审条件

替换供应商、增加多轮记忆或工具调用前，重新核对字段许可、取消回调、额度占用和输出核验，不能默认复用原数据授权。

## 证据与验证

[TechnicalAgent.java](../../src/main/java/com/hui/signaldeck/ai/TechnicalAgent.java) · [AnalysisController.java](../../src/main/java/com/hui/signaldeck/ai/AnalysisController.java) · [AnalysisPolicy.java](../../src/main/java/com/hui/signaldeck/ai/AnalysisPolicy.java) · [AnalysisTest.java](../../src/test/java/com/hui/signaldeck/ai/AnalysisTest.java)

用模拟端点核对未知 focus 在取数前被拒、敏感词跨片段拦截和失败后并发名额释放。
