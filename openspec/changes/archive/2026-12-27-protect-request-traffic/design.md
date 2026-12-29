## Context

RequestGate 按来源和账号限制注册及 AI，MarketController.execute 在业务层提供账号分钟限制。AnalysisPolicy 和 AiLedger 管理实际生成。ADR-015 在出站处独立熔断。当前缺少跨账号、按入口业务组限制瞬时流量的保护。

## Goals / Non-Goals

保护用户确认的五组入口。保留 AUTH-03、AI-06、AI-11、MKT-05、NEWS-04 和 ADR-004、011、014、015。登录只涵盖提交凭据，AI 只涵盖两条生成流。没有新增用户热点参数、外部规则中心、集群限流或第三方请求。无需数据库、前端或历史数据迁移。

## Decisions

- RequestGate 先执行，已拒绝的来源不挤占共享额度。新增 MVC 拦截器在参数解析和控制器之前，使用 Spring 已匹配的路由模板，跳过异步再分派及 OPTIONS。只对固定分组名申请 Sentinel IN 资源，立即释放，不将账号、地址、查询词、股票、原始路径交给 Sentinel。
- 单实例启动时从 signaldeck.sentinel.flow 读取各组正整数 QPS。默认注册 5、登录 20、AI 10、行情 100、资讯 60。注册已有实例每分钟 60 次，适当容许短时并发。行情轮询和资讯多图加载留出更大余量。首版为可调初值，未据此承诺生产吞吐量。
- 保留其他资源的流控规则，降级规则独立。超限立即返回并禁止缓存。普通接口沿用 HTTP 200 和 JSON 业务码 42900，AI 沿用 HTTP 200 和 failure 事件，封面使用 HTTP 429 空响应。正常请求不追加响应头。
- 验收用实际 Sentinel 规则和 MockMvc，检查阈值、恢复、分组隔离、协议、拦截顺序、关闭和资源回收。使用 H2 与本机模拟服务做隔离打包回归。

## Risks / Trade-offs

统计按 JVM 和 Sentinel 采样窗口生效，高并发下允许近似误差。业务组内共享，不能保证用户公平或跨实例总量。通过前置 RequestGate 的请求已计为一次入口尝试，后续 QPS 拒绝不会触发生成或用量预留。规则由单个应用上下文管理，新增动态规则源前须复审。将 signaldeck.sentinel.flow.enabled 设为 false 并重启即可单独停用入口 QPS。
