# 工程架构与数据边界

## 从页面追到数据

[前端入口](../signaldeck-front/src/main.ts) 挂载 App.vue，App 根据会话和预览状态进入 Market.vue。导航、公共搜索和自选状态在页面层协调。开发代理见 [Vite 配置](../signaldeck-front/vite.config.js)，默认将 /api 转到本机 8123。[前端 API](../signaldeck-front/src/api.ts) 和 [契约断言](../signaldeck-front/tests/api.contract.ts) 是排查返回类型的起点。

后端以 [pom.xml](../pom.xml) 和 [应用入口](../src/main/java/com/hui/signaldeck/SignalDeckApplication.java) 为准。Java 17、Spring Boot 4.2.0、Spring MVC、MyBatis-Flex、MySQL、Caffeine、LangChain4j、Sentinel Core。下表类名相对 [Java 主包](../src/main/java/com/hui/signaldeck)，前端名称相对 [src](../signaldeck-front/src)。

| 用户操作 | 客户端 | API 与后端处理 | 数据归属 |
|---|---|---|---|
| 登录、退出 | App.vue | /api/user → UserController → UserServiceImpl | 用户表和服务端会话 |
| 看盘与板块 | useMarket、SectorBoard | /api/market → MarketController → MarketServiceImpl、MarketHistory、MarketSectors、MarketReference | 同花顺扶摇与实例缓存 |
| 维护自选 | useWatchlist、useWatchDrag | /api/watchlist → WatchlistController → WatchlistService | 账号私有关系，展示时组合行情 |
| 浏览资讯 | NewsCenter、useNews | /api/market/news → MarketNews、TopicImages | 公共资讯、详情与图片缓存 |
| 个股分析 | TechnicalAnalysis、AnalysisReport | /api/ai/technical → AnalysisController → TechnicalFacts、TechnicalAgent | 技术指标与第三方模型流 |
| 板块选股 | IndustrySelection、FinancialPanel | /api/selection → SelectionController → IndustrySelection、CombinedSelection | 批次、财报快照、版本化解读 |
| 验证策略 | StrategyValidation、ValidationChart | /api/selection/validation → ValidationController | ValidationJob 写入，页面查留档 |

普通 JSON 统一检查 BaseResponse 的 code、data 和 message，不能仅判断 HTTP 状态。SSE 流中错误另见 AI-03。上游协议集中在 [FuyaoClient](../src/main/java/com/hui/signaldeck/integration/fuyao/FuyaoClient.java)。行情源和大模型的访问凭据只在后端处理，不复制本地配置文件内容。

[RequestFlow](../src/main/java/com/hui/signaldeck/security/RequestFlow.java) 在 RequestGate 之后按注册、登录、AI、行情、资讯五组执行单实例 QPS 限制。只计初始请求，流式会话按原流程管理。见 [ADR-016](adr/016-entry-flow.md)。

[UpstreamGuard](../src/main/java/com/hui/signaldeck/integration/UpstreamGuard.java) 在外部请求边界保护模型和同花顺。模型共享异步资源，同花顺分五类资源。开关和阈值见[运行说明](standards/ai-security.md)，计数边界见 [ADR-015](adr/015-upstream-circuit.md)。

## 数据表与约束

[Mapper 目录](../src/main/java/com/hui/signaldeck/mapper) 中 UserMapper、UserWatchlistMapper、SelectionMapper 使用 BaseMapper，FinancialMapper 与 ValidationMapper 采用专用映射方法。核对 SQL 时同时检查参数绑定、JSON 结构和业务唯一键。

| 建表依据 | 数据及标识 | 变化时检查 |
|---|---|---|
| [自选表](../doc/sql/user_watchlist.sql) | user_watchlist 唯一用户代码、唯一用户名额 | 已有 user 表、事务锁、取消恢复 |
| [技术榜](../doc/sql/selection.sql) | selection_run 发布键唯一，selection_result 按批次和代码，selection_explanation 再加提示词版本 | 发布幂等、历史详情、缓存版本 |
| [财报](../doc/sql/selection-financial.sql) | selection_financial 按代码与报告期，selection_comparison 按批次与策略 | 首次有效观测、版本隔离 |
| [验证](../doc/sql/selection-validation.sql) | selection_tracking 唯一信号日与行业，selection_performance 和 selection_statistics 按批次与窗口 | 结算补查、指标分母、历史兼容 |

技术榜、财报、验证脚本按表中顺序理解依赖。自选表独立依赖用户表。脚本说明不代表所有环境已执行。阅读文档和单元测试无需对业务库执行脚本。

## 运行边界

- [模型调用安全](standards/ai-security.md) 采用外置配置、请求入口限流与本地持久化预留。账本仅供单实例使用，不参与业务数据库事务。

- 前端 Vue 3 + TypeScript + Vite + ECharts。共享主题与图表的修改会同时影响行情、自选和 AI 页面。Node 24 为前端 CI 基线，Java 编译目标与本机安装的 JDK 版本分开看。
- selection.enabled 控制内部研究功能，selection.warm-boards、selection.financial-boards 和 selection.validation-boards 各有职责。没有有效批次时不能凭页面刷新时间生成已更新提示。
- 数据库唯一键可约束最终落库。进程内缓存、正在执行的任务和配额不跨实例。增加实例前评估调度互斥、共享会话、限流与请求放大。当前不假定已具备分布式协调。
