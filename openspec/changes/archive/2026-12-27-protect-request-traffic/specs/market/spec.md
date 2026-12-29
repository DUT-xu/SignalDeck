## ADDED Requirements

### Requirement: MKT-06 行情查询入口流控

系统 SHALL 对行情控制器下除资讯外的查询统一执行实例 QPS 限制，保留原账号限制。

#### Scenario: 行情突发流量

- **WHEN** 该组达到阈值后收到新的行情查询
- **THEN** 返回 JSON 业务码 42900，不调用行情服务，不挤占资讯额度
