# 资讯与专题

## NEWS-01 频道与查询

登录后 GET /api/market/news。flash 为快讯，notices 为公告，moves 为异动，topics 为专题。仅公告和异动允许按单只股票筛选，指数不适用。异动按上海日期，缺省日期先展开成当天再缓存，不允许未来日期或游标。自选资讯由前端聚合，接口频道参数保持不变。

## NEWS-02 翻页与增量

首次加载不带游标。加载更早内容时原样传回上次 nextCursor，按字符串处理，不能把长序号转成 JS 数字。仅快讯增量请求将首条 seq 作为 cursor，并传同一条的 time 作为 since。新增按 ID 去重，保留历史向后翻页的位置。切换条件清空旧游标，丢弃过期响应。前台快讯活跃时段每分钟刷新，非活跃时段降为每 5 分钟，与行情休市暂停分开。

## NEWS-03 缓存与来源

MarketNews 采用进程内 Caffeine，列表键由频道、游标、增量时间、日期、股票组成。以下为写入后过期，读取不续期。服务重启后不能依赖这些缓存恢复资讯历史。

| 对象 | 最大条数 | 有效期 |
|---|---:|---:|
| 快讯、全市场公告共用 feeds | 256 | 45 秒 |
| 个股正式公告 | 128 | 15 分钟 |
| 异动 | 16 | 60 秒 |
| 专题 | 64 | 5 分钟 |
| 详情 | 256 | 6 小时 |

详情和专题图分别走 news/detail 与 news/cover 的对应处理。区分首图和缩略图。核验允许来源与格式，原文链接限制到同花顺允许域名。正文、标题和外部链接均按不可信数据处理。

## NEWS-04 资讯上游故障隔离

快讯、异动、专题、公告与详情的扶摇请求共享资讯资源。有效缓存仍直接复用，熔断时未命中的请求沿用不可用处理，不写入空页，不延长有效期。独立的图片下载不经过该入口。供应商限流仍触发共享冷却。见 [隔离测试](../../src/test/java/com/hui/signaldeck/integration/fuyao/FuyaoProtectionTest.java) 和 [缓存测试](../../src/test/java/com/hui/signaldeck/service/impl/MarketServiceTest.java)。

## NEWS-05 资讯入口流控

快讯、公告、专题等列表与详情请求和专题封面共用每实例默认 60 QPS，与行情独立。超限时普通接口返回 42900，封面返回 HTTP 429 和空响应体，均禁止缓存。正常封面的浏览器缓存与 NEWS-03 的服务端时效不变。 见 [MVC 测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowMvcTest.java) 与 [规则测试](../../src/test/java/com/hui/signaldeck/security/RequestFlowTest.java)。

## NEWS-06 自选资讯

全部自选按当前 A 股名称和独立代码匹配已加载快讯、公告快讯和当日异动的标题及摘要。可能遗漏别名或仅在正文出现的股票。选单股后快讯仍按文本筛选，异动和正式公告携带该股代码，正式公告仅展示日期并打开公告解读。预览仅使用模拟内容。

文章按 detailId 去重，缺失时用 id，合并关联股票。正式公告和异动各用独立标识空间。按时间倒序展示，各来源独立保存游标。刷新沿用快讯频率，替换当日异动，保留历史翻页位置。部分失败提示重试。成员同步见 [WATCH-05](watchlist.md)。

**核对入口** [自选聚合](../../signaldeck-front/src/watchNews.ts) · [聚合测试](../../signaldeck-front/tests/watchNews.test.js) · [频道和缓存](../../src/main/java/com/hui/signaldeck/service/impl/MarketNews.java) · [图片处理](../../src/main/java/com/hui/signaldeck/service/impl/TopicImages.java) · [请求状态](../../signaldeck-front/src/useNews.ts) · [资讯测试](../../signaldeck-front/tests/news.test.js) · [图片测试](../../src/test/java/com/hui/signaldeck/service/impl/TopicImagesTest.java)。
