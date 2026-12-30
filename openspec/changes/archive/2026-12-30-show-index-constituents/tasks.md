## 1. MKT-07 指数成分股

- [x] 1.1 实现鉴权、名单与快照聚合、缓存和排名测试
- [x] 1.2 接入行情页、刷新与预览，验证接口类型
- [x] 1.3 验证服务端及前端、模拟浏览器交互并同步领域文档

## 验证记录

- JDK 17 下运行 .\mvnw.cmd -o "-Dcsp.sentinel.log.dir=target/sentinel-logs" "-Dtest=IndexConstituentsTest,MarketControllerTest,MarketServiceTest,RequestFlowTest,FuyaoProtectionTest" test，25 项通过。覆盖鉴权、白名单、目录过滤、去重、跨批次排名、跨日排除、回退及上游保护。
- signaldeck-front 运行 npm.cmd run check，81 项测试、ESLint、类型检查与构建通过。Vite 提示存在较大构建分块。
- 无头 Chrome 模拟登录和预览，验证六个指数、排行榜、折叠、快速切换、个股跳转、空数据、重试及会话过期。修复 320 像素列宽后复测 320 至 1440 像素，无横向溢出。检查桌面浅色和手机深色截图。
- 未调用生产行情、数据库或模型，未验证供应商实际授权及线上延迟。
