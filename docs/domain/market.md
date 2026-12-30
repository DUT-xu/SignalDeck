# 行情、K 线与板块

## MKT-01 标的身份

完整代码包含市场后缀。000001.SH 与 000001.SZ 是不同标的。搜索结果用规范代码关联，代码格式通过后还要检查资产类型与目录。指数白名单当前包含 10 个标的，首组含上证指数、深证成指、创业板指、北证50。上市板块标签、所属行业和概念是三个不同维度。板块指数按六位代码加 .TI 及目录校验。

## MKT-02 三种时间

1. 上游 timestamp 代表数据源时间。旧数据降级保留原时间及 stale 标记。不能用前端点击刷新时刻覆盖。
2. 服务端 fetchedAt 用于判断快照能否复用。盘中 TTL 代码默认 15 秒，可配置，限制在 1 至 120 秒。休市最多复用 5 分钟。跨日、跨 09 时 15 分和 13 时开盘边界需重判。缓存期限不能推算上游刷新频率。
3. 浏览器行情轮询按上海时间工作日 [09:15,11:30)、[13:00,15:00) 判断，每 30 秒调度。结合 trading-day 判断节假日，日历暂时失败沿工作日时段并在 5 分钟后重试。首屏、手动刷新和恢复前台另行处理。服务端 fresh 的时段判断包含收盘所在分钟，两端不可简单共用一个边界断言。

## MKT-03 价格、量与图

- overview 指数缩略线取最近 30 个已完成交易日的收盘价。缺少小图不应使报价失败。主图 bars 可以包含 partial。自选股和板块缩略图使用近 20 个交易日，同一指数加入自选后也按此窗口展示。
- 个股区分复权口径，指数不套用个股复权。图表 candle 元组顺序为开、收、低、高。价格缺失用图表占位符，均线遇到缺失不跨缺口拼接。成交量按股、成交额按元换算展示。
- 量柱随本周期收盘与开盘比较，收高红、收低绿、相等或缺失用中性色。不能据此推断主动买卖差额。报价日涨跌另看昨收。
- 图表及技术指标先用完整可用历史计算，再裁剪展示窗口。AI 报告使用已完成 K 线，详见 [AI-01](ai.md)。

## MKT-04 板块

MarketSectors 的 boards 缓存按 industry、cn_concept 两类键存整组快照，最多 2 项，写入 5 分钟过期。先合并批次并排名，再分页补可见走势。昨收模式不能混入盘中价。热力图取有效正成交额，按金额降序、代码稳定排序，页面只显示前 10 或 30。面积代表成交额，色阶代表涨跌幅。行业选股另用 [SEL-01](selection.md) 的盘后批次。

## MKT-05 同花顺外部调用保护

[客户端](../../src/main/java/com/hui/signaldeck/integration/fuyao/FuyaoClient.java) 对个股和指数价格快照、价格历史、参考数据（含估值）、财报与资讯分别统计。原有两路并发、等待后复查、权限暂停和限流冷却保持生效。网络超时、服务端异常、业务码 5001 至 5003 和损坏的通用响应计入故障。普通 HTTP 4xx（408 超时除外）、无效标的与等待并发许可失败不触发熔断。熔断阻断沿用暂时不可用处理，旧快照仍受 MKT-02 约束。见 [故障隔离测试](../../src/test/java/com/hui/signaldeck/integration/fuyao/FuyaoProtectionTest.java) 与 [规则测试](../../src/test/java/com/hui/signaldeck/integration/UpstreamGuardTest.java)。

## MKT-06 行情查询入口流控

行情控制器中除资讯外的查询共享每实例默认 100 QPS。组限流在进入业务前返回 42900，不消耗下游行情调用。放行后仍按原有规则鉴权，经过 execute 的查询仍受每账号每分钟 60 次限制。 见 [MVC 测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) 与 [规则测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowTest.java)。

## MKT-07 指数成分股行情

登录后 GET /api/market/constituents?code=000300.SH，限上证50、沪深300、中证500、中证1000、科创50和创业板50。按[同花顺指数成分](https://fuyao.aicubes.cn/docs/api-reference/a-share-index/)完整代码去重，使用个股目录核对股票与名称。以指数代码和上海日期缓存名单一小时，最多六项。每批最多 200 只，请求最多五批[个股快照](https://fuyao.aicubes.cn/docs/api-reference/prices/)。按指数缓存整榜，最多六项，五分钟后过期，其间沿用 MKT-02 判断新鲜度。允许回退的故障只使用抓取不足 120 秒的整榜，保留原时间并标记缓存。

总数按成分名单计算。有效数取最新快照上海日期内，最新价为正且有涨跌幅的股票数。涨跌幅为相对昨收的百分数，零为平盘。榜单时点取各批快照的最新时间。成交额按元排正值前十，反映交易活跃度，未采用指数权重。涨幅榜取正值降序，跌幅榜取负值升序，同值按完整代码升序。预览使用虚构样本。见[聚合实现](../../src/main/java/com/hui/signaldeck/service/impl/IndexConstituents.java)、[榜单组件](../../signaldeck-front/src/IndexConstituents.vue)、[后端测试](../../src/test/java/com/hui/signaldeck/service/impl/IndexConstituentsTest.java)和[预览测试](../../signaldeck-front/tests/indexBoard.test.js)。

**核对入口** [代码目录](../../src/main/java/com/hui/signaldeck/service/impl/MarketReference.java) · [快照](../../src/main/java/com/hui/signaldeck/service/impl/MarketServiceImpl.java) · [板块](../../src/main/java/com/hui/signaldeck/service/impl/MarketSectors.java) · [轮询](../../signaldeck-front/src/marketPolling.ts) · [量柱](../../signaldeck-front/src/market.ts) · [热力图](../../signaldeck-front/src/SectorHeatmap.vue)。

**回归入口** [行情服务测试](../../src/test/java/com/hui/signaldeck/service/impl/MarketServiceTest.java) · [轮询测试](../../signaldeck-front/tests/marketPolling.test.js) · [指标测试](../../signaldeck-front/tests/indicators.test.js) · [热力图测试](../../signaldeck-front/tests/heatmap.test.js)。
