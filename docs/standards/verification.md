# 测试与交付清单

按影响范围选择检查。测试入口表示可用于回归，不保证每一条业务规则已有自动化断言。新增或更改规则时，将边界样本落实到测试方法，再在领域页链接。

## 研发资料与示例

在根目录用 Node 24 运行 `node tools/engineering/check.mjs` 检查 [决策索引](../adr/README.md)、领域编号、证据和链接。运行 `node --test tools/engineering/examples.test.mjs` 回放 [工程样本](../engineering/fixtures/examples.json)。这些断言只覆盖列出的合成输入。新增或变更业务行为仍需在对应模块补回归用例。

## 可复现命令

规格变更先按 [OpenSpec 手册](openspec.md) 严格校验当前差量。归档后在根目录运行 `node tools/openspec/check.mjs`，确认领域编号与主规格一一对应。场景条数仅表示验收描述数量。

前端在 signaldeck-front 下使用 Node 24。新工作区先 npm ci，已有匹配依赖时直接运行以下命令。

```powershell
npm.cmd run check
```

该命令运行 ESLint、Node 测试、vue-tsc（含接口类型断言）及 Vite 生产构建。单独排查可运行 npm.cmd run typecheck 或 node --test tests/watchlist.test.js。[前端 CI](../../.github/workflows/frontend.yml) 之外，[凭据 CI](../../.github/workflows/credentials.yml) 负责索引扫描、Maven 打包及应用资源检查。浏览器截图回归需单独执行。

后端在仓库根目录运行。以下离线命令要求 Maven Wrapper 和依赖已缓存。新环境如需下载依赖，移除 -o 并确认仓库可用。运行前核对 [隔离测试配置](../../src/test/resources/market-test.properties) 及环境覆盖，使用 H2、固定输入或模拟服务。模型和扶摇模拟测试需要本机回环端口。Sentinel 规则按 JVM 管理，涉及规则切换的用例串行执行。

```powershell
.\mvnw.cmd -o "-Dcsp.sentinel.log.dir=target/sentinel-logs" undefined
```

从根目录再按 [安全运行说明](ai-security.md) 执行扫描。上述命令只读取类路径配置。用量测试用临时 H2 文件，接入测试用回环服务。实盘、真实模型及外部数据库不属于此命令的范围。

## 按变更选验证点

| 影响面 | 建议入口 | 补充验收 |
|---|---|---|
| 用户、自选 | WatchlistServiceTest、MarketControllerTest、watchlist.test.js | 两个会话切号，争用最后一格，冲突后重新读，首尾移动 |
| 行情、K 线 | MarketServiceTest、IndexConstituentsTest、indexBoard.test.js、marketPolling.test.js、market.test.js、indicators.test.js | 跨午休、复权切换、缺历史、局部降级、成分股分批排名与指数切换 |
| 板块 | sectors.test.js、heatmap.test.js | 行业与概念切换，10/30，昨收、空成交额 |
| 资讯 | TopicImagesTest、news.test.js、watchNews.test.js | 增量与历史交错、长序号、切换标的、图片失败、自选增删及跨页同步、聚合去重与部分失败 |
| 入口流控 | RequestFlowTest、RequestFlowMvcTest、RequestGateTest | 五组独立、阈值与恢复、来源检查顺序、异步再分派、JSON、SSE 和图片拒绝 |
| 上游熔断 | UpstreamGuardTest、ModelProtectionTest、FuyaoProtectionTest、MarketServiceTest | 阈值等号、探测恢复、缓存复核、预算、取消和超时、权限与冷却、接口隔离 |
| 模型 | AnalysisTest、ModelInputTest、ModelProtectionTest、ReportSecurityTest、analysisStream.test.js、typewriter.test.js | 大额数值与隐私文本对照、拒绝日志脱敏、分片、拒答、取消后重试、缓存复核、输入边界、指标错配、输出校验失败后保留已审核章节 |
| 选股与财报 | IndustrySelectionTest、FinancialFactsTest、selectionTiming.test.js、financialSummary.test.js | 同分、阈值、旧榜、金融行业、未来披露、样本不足 |
| 策略验证 | StrategyValidationTest、validation.test.js | 未结算、缺行情、无配对、两榜数量不等 |

## 上线和验证边界

- 页面或交互变更建议固定时钟与响应，比较 1440 × 960、390 × 844 等视口。检查导航、图表重排、字体、滚动、主题和窄屏溢出。记录使用的模拟数据与真实调用范围。
- 名含 Live 的测试及 FuyaoLiveIT 需逐项核对外部调用、额度、数据库写入和必要开关。默认回归不运行这些测试。不要把未执行、跳过或模拟通过写成已完成线上联调。
- 仅文档变更核对相对链接、规则编号、命令及引用路径。改前改后按文件内容对比业务源码、配置、SQL 和测试，避免将工作区原有改动算成本次改动。编译产物、依赖目录和本地日志不属于业务源码。
- 交付记录包括关联规则、实际命令、通过和失败数、未测范围、剩余风险。涉及数据库时额外说明是否执行脚本及回滚路径。
