## Why

现有 AUTH-03、AI-06 管理来源和账号额度，AI-11、MKT-05、NEWS-04 处理外部服务故障。多个来源同时发起短时请求仍会集中占用应用资源。用户确认第三阶段对注册、登录、AI、行情和资讯按业务组实施单实例 QPS 限流。

## What Changes

- 复用 Sentinel Core，配置五个固定入口资源，各组独立、超限立即返回。原有来源与账号检查优先。
- 沿用 JSON 业务错误与 SSE 失败事件，封面请求超限返回 HTTP 429 和空响应。保留正常请求、缓存、预算和熔断逻辑。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- account: AUTH-04 注册与登录独立限流、开关和通用入口约束。
- ai: AI-12 两个流式生成接口共享入口额度。
- market: MKT-06 行情查询共享入口额度。
- news: NEWS-05 资讯列表、详情与封面共用独立额度。

## Impact

增加 MVC 拦截器、启动配置、测试、运维说明与 ADR。无新增外部服务、数据库、前端字段、依赖或动态规则中心。
