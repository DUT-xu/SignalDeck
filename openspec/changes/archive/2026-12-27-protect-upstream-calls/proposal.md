## Why

连续的外部服务故障会占用模型生成和行情请求名额。已有 AI 用户配额、预算、内容审核和同花顺共享冷却需要继续工作。

## What Changes

- 第一阶段引入 Sentinel Core，在服务端统一定义固定资源名、可配置异常比例规则与关闭开关。
- 第二阶段保护 DeepSeek 流式生成和同花顺请求，熔断时沿用已审核缓存、已有 SSE 终态和行情降级。
- 保留 RequestGate、AnalysisPolicy、AiLedger，不接入 Dashboard、集群、入口 QPS 或用户热点参数限流。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- ai: AI-11 模型服务故障隔离、异步清理与预算边界。
- market: MKT-05 同花顺外部请求熔断与故障恢复。
- news: NEWS-04 资讯故障隔离与缓存复用。

## Impact

后端依赖、外部服务调用、配置、测试和运维说明。无 DDL、前端协议、用户额度、历史数据或选股规则变化。
