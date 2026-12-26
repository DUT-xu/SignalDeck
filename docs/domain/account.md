# 用户与会话

## AUTH-01 身份来源

注册和登录通过 /api/user/register、/api/user/login。账号至少 4 个字符，密码至少 8 个字符，注册校验两次输入。登录成功把用户放入 Session。GET /api/user/get/login 按会话身份读取当前用户，POST /api/user/logout 移除登录态。返回给浏览器使用 VO，避免把密码字段带到前端。

## AUTH-02 访问边界

- 访客在 #/preview 本地体验模拟行情，登录后进入真实业务。路由可见性不能单独完成鉴权。受保护接口检查 @AuthCheck，管理员操作另查 mustRole。登录态读取与具体控制器的鉴权路径需分别检查。
- 涉及账号的操作以会话身份为准。前端切号时隔离列表、缓存和未完成请求。测试应覆盖未登录、越权、会话失效、账号切换和退出后重放。
- 现状记录：UserServiceImpl 仍采用固定盐 MD5。该实现留作迁移风险项，不作为新功能示例。凭据升级、历史账号兼容和会话失效策略需另立需求。本次未改认证代码。

**核对入口** [用户服务](../../src/main/java/com/hui/signaldeck/service/impl/UserServiceImpl.java) · [权限拦截](../../src/main/java/com/hui/signaldeck/aop/AuthInterceptor.java) · [用户入口](../../src/main/java/com/hui/signaldeck/controller/UserController.java) · [页面会话](../../signaldeck-front/src/App.vue)。[行情隔离测试](../../src/test/java/com/hui/signaldeck/controller/MarketControllerTest.java) 和 [自选切号用例](../../signaldeck-front/tests/watchlist.test.js) 覆盖部分边界，尚未找到独立覆盖完整注册、登录、退出和管理员权限矩阵的测试。
