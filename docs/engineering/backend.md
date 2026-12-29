# 后端接口与扶摇接入

从 [接口契约单](templates/endpoint.md) 开始。普通 JSON 与 SSE 分开处理，后者见 [流式协议](ai.md)。

新增扶摇端点须在 [FuyaoClient](../../src/main/java/com/hui/signaldeck/integration/fuyao/FuyaoClient.java) 确认资源归属。沿用固定路径、共享冷却和许可复查。用本地 HTTP 请求计数验证熔断隔离和业务拒绝，见 [ADR-015](../adr/015-upstream-circuit.md)。

新增或变更接口时检查 [RequestFlow](../../src/main/java/com/hui/signaldeck/security/RequestFlow.java) 的路由分组与响应类型。读取 Spring 匹配模板，避免将 URL 或用户信息用作资源名。检查 [MVC 测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) 和 [ADR-016](../adr/016-entry-flow.md)。

## 现有纵向样例

以 MKT-01 的行业标签为例。/api/market/industries 接受 codes，返回完整代码到行业名称列表的映射。单次按 1 至 20 个完整个股代码组织，指数不参与。没有匹配时保留空数组语义，整次失败由调用方显示暂不可用。用户可见名称与代码分别解析，避免把行业名当上市板块。

| 层次 | 改动入口 | 验收点 |
|---|---|---|
| 入口 | [MarketController](../../src/main/java/com/hui/signaldeck/controller/MarketController.java) | @AuthCheck、会话用户、参数及错误映射 |
| 编排 | [MarketServiceImpl](../../src/main/java/com/hui/signaldeck/service/impl/MarketServiceImpl.java) 与 [MarketReference](../../src/main/java/com/hui/signaldeck/service/impl/MarketReference.java) | 代码规范化、去重、身份、分批、按代码关联 |
| 适配 | [FuyaoClient](../../src/main/java/com/hui/signaldeck/integration/fuyao/FuyaoClient.java) 和 [FuyaoData](../../src/main/java/com/hui/signaldeck/integration/fuyao/FuyaoData.java) | 供应商字段和业务码不直接暴露给页面 |
| 返回 | [MarketViews](../../src/main/java/com/hui/signaldeck/model/vo/market/MarketViews.java) 与 [前端契约](../../signaldeck-front/src/types/market.ts) | 优先复用已有视图，区分合法空值、缺字段、整批失败 |
| 调用 | [api.ts](../../signaldeck-front/src/api.ts) 与 [接口类型断言](../../signaldeck-front/tests/api.contract.ts) | 校验正确输入与预期报错用例，传入取消信号 |

### 复用入口写法

以下是已有概览接口的简化片段。新增同类接口时替换路径、视图和服务方法，保持请求线程获取用户，工作线程只处理数据。

```java
@AuthCheck
@GetMapping("/overview")
public BaseResponse<Quotes> overview(
    @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user) {
    return execute(user, market::overview);
}
```

### 失败路径

- 使用 execute 的行情请求按账号共用一分钟计数，当前上限 60 次，整体等待上限 8 秒。上游客户端默认连接 2 秒、读 4 秒。拆分多个调用要估算累计等待和并发上限，不能把单请求超时乘以批次数当作入口预算。
- 对正常 HTTP 状态仍校验供应商 code、data 形状和 item 内容。4001 按 Retry-After 共享冷却，并发取最晚恢复时间。2001、2003 暂停对应路径 5 分钟。不要在页面绕过冷却连续重试。
- 分批响应必须按完整代码对齐。输入甲乙、返回乙甲时依旧正确。缺乙、重复乙、上游返回未知代码、无权限、取消、超时各写一个预期，明确何时允许局部展示。
- 先在 [适配器测试](../../src/test/java/com/hui/signaldeck/integration/fuyao/FuyaoClientTest.java) 与 [服务测试](../../src/test/java/com/hui/signaldeck/service/impl/MarketServiceTest.java) 用固定响应验证。日志只保留允许的路径标识、耗时、数量和错误分类。
