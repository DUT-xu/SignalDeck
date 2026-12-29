## ADDED Requirements

### Requirement: NEWS-05 资讯入口流控

系统 SHALL 将资讯列表、详情与封面计入同一实例 QPS 资源，与行情查询独立。

#### Scenario: 资讯目录和正文超限

- **WHEN** 资讯额度用尽后请求列表或详情
- **THEN** 返回 JSON 业务码 42900，不调用资讯服务

#### Scenario: 图片超限

- **WHEN** 资讯额度用尽后请求封面
- **THEN** 返回 HTTP 429 和空响应体，禁止缓存，正常封面缓存策略不变
