# 用户与会话
## AUTH-05 刷新恢复导航

会话检查后，[导航状态](../../signaldeck-front/src/useNavigation.ts) 从当前浏览器历史条目恢复主页面、AI 洞察子页和资讯栏目。不同账号与访客按身份隔离。全新入口默认行情，子页默认个股分析和快讯。切换时仅更新当前条目，不改变地址或增加后退步骤。历史写入受限时仍可在页面内切换。

导航只记录身份范围及允许的页面选项，不能用于鉴权。刷新后重新读取页面数据，不保存报告、搜索、弹窗或个股选择，不自动发起 AI 生成。恢复资讯和 AI 洞察时跳过行情概览与轮询，回到行情时正常加载。见 [导航回归用例](../../signaldeck-front/tests/navigation.test.js)。


## AUTH-01 身份来源

注册和登录通过 /api/user/register、/api/user/login。账号至少 4 个字符，密码至少 8 个字符，注册校验两次输入。登录成功把用户放入 Session。GET /api/user/get/login 按会话身份读取当前用户，POST /api/user/logout 移除登录态。返回给浏览器使用 VO，避免把密码字段带到前端。

## AUTH-02 访问边界

- 访客在 #/preview 本地体验模拟行情，登录后进入真实业务。路由可见性不能单独完成鉴权。受保护接口检查 @AuthCheck，管理员操作另查 mustRole。登录态读取与具体控制器的鉴权路径需分别检查。
- 涉及账号的操作以会话身份为准。前端切号时隔离列表、缓存和未完成请求。测试应覆盖未登录、越权、会话失效、账号切换和退出后重放。
- 现状记录：UserServiceImpl 仍采用固定盐 MD5。该实现留作迁移风险项，不作为新功能示例。凭据升级、历史账号兼容和会话失效策略需另立需求。本次未改认证代码。

## AUTH-03 注册防滥用

按容器来源地址统计注册尝试，默认滚动一分钟 3 次、上海自然日 10 次，实例每分钟 60 次。注册失败也计入。超出时在解析正文前返回业务码 42900，不占用登录额度。详见 [请求限流](../../src/main/java/com/hui/signaldeck/security/RequestGate.java)、[隔离测试](../../src/test/java/com/hui/signaldeck/security/RequestGateTest.java) 和 [代理约定](../standards/ai-security.md)。

## AUTH-04 实例入口分组流控

[RequestFlow](../../src/main/java/com/hui/signaldeck/security/RequestFlow.java) 对注册、登录、AI、行情、资讯独立计量。在已有入口来源与账号检查之后、参数解析之前执行。注册与登录提交默认分别为每实例每秒 5、20 次。超限返回 42900，不调用业务读写。读取会话和退出不占用登录额度。通过原有检查的注册和 AI 请求已计一次尝试。预检和异步再分派不重复扣减。参数与回退见[运行说明](../standards/ai-security.md)。 见 [MVC 测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) 与 [规则测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowTest.java)。

**核对入口** [用户服务](../../src/main/java/com/hui/signaldeck/service/impl/UserServiceImpl.java) · [权限拦截](../../src/main/java/com/hui/signaldeck/aop/AuthInterceptor.java) · [用户入口](../../src/main/java/com/hui/signaldeck/controller/UserController.java) · [页面会话](../../signaldeck-front/src/App.vue)。[行情隔离测试](../../src/test/java/com/hui/signaldeck/controller/MarketControllerTest.java) 和 [自选切号用例](../../signaldeck-front/tests/watchlist.test.js) 覆盖部分边界，尚未找到独立覆盖完整注册、登录、退出和管理员权限矩阵的测试。
