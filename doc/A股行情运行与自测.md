# SignalDeck A 股行情运行与自测

本模块为 Java 后端提供只读行情查询。开发方案见[同花顺 A 股行情后端接入方案](./同花顺A股行情后端接入方案.md)。登录、用户表和前端模拟行情的行为保持原样。实际调用权限、刷新频率及对外展示许可需用已获授权的同花顺账号确认。

## 启用方式

行情配置位于 [application-local.yml](../src/main/resources/application-local.yml)。本机未指定其他环境时由本地 `application.yml` 的 `spring.profiles.default` 加载 `local`。其他机器若无该文件，可在 IDEA 的 Active profiles 中指定 `local`。

```yaml
fuyao:
  enabled: true
  api-key: "${FUYAO_API_KEY:}"
  snapshot-ttl-seconds: 15
```

在 [同花顺 API Key 管理](https://fuyao.aicubes.cn/admin/)签发专用密钥，在 IDEA 的 SignalDeckApplication 运行配置中设置环境变量 `FUYAO_API_KEY`，再重启后端。YAML 受 Git 跟踪，请勿写入真实密钥。交易时段快照缓存为 15 秒，可选 1 至 120 秒。缺少密钥或关闭开关时，行情模块不请求外部数据，已登录用户查询有效标的会收到业务码 `50001`。已有用户功能可独立使用。

如果已经从 IDEA 启动后端，不要再启动同端口实例。需要从命令行启动时，在项目根目录运行 `./mvnw.cmd spring-boot:run`。下方示例沿用本机现有配置 `localhost:8123/api`，其他环境按实际配置替换。

## 用 Knife4j 联调

1. 进入 [Knife4j](http://localhost:8123/api/doc.html)，先用已有的测试账号请求 `POST /user/login`，提交字段为 `userAccount` 和 `userPassword`。在同一浏览器、同一主机名下继续请求，让浏览器带上 Session Cookie。
2. 展开「A 股行情」，依次调用下列 GET 接口。以下 URL 带有应用上下文 `/api`，在 Knife4j 中只需填写对应参数。

| 请求示例 | 应检查的结果 |
| --- | --- |
| `/api/market/trading-day` | `data` 为布尔值，表示上海当天是否为交易日。午休、盘后仍按当天日历返回，日历不可用时返回业务码 `50001` |
| `/api/market/overview` | 按市场概览（上证指数、深证成指、创业板指、北证50）、规模指数（上证50、沪深300、中证500、中证1000）、特色指数（科创50、创业板50）顺序返回 10 个指数，概览小图使用最近 30 个已完成交易日的收盘价。自选股和板块小图保留近 20 日。历史权限不足时仍可提供快照，`recentCloses` 可能为空 |
| `/api/market/sectors` | 行业板块涨幅榜。默认按涨跌幅降序取第一页 10 条 |
| `/api/market/sectors?tag=cn_concept&sort=turnover&order=desc&page=1&size=10` | 概念板块按成交额降序，当前页附近 20 个已完成交易日的收盘价 |
| `/api/market/search?q=平安&limit=10` | 关键词长度 1 至 40，返回条数 1 至 20。记录完整 `thscode` 和 `assetType` |
| `/api/market/quotes?codes=000001.SH,000001.SZ,600519.SH` | 同号指数和股票分别返回，顺序与请求一致，缺项列入 `unavailableCodes`。最多 20 项，不能传裸代码 |
| `/api/market/industries?codes=600519.SH,300750.SZ` | 1 至 20 个完整个股代码，按代码返回行业名称数组。无匹配时为空数组，概览指数不参与查询 |
| `/api/market/bars?code=600519.SH&interval=1mo&from=2025-01-01&to=2025-12-31&adjust=forward` | 个股可选 `1d`、`1w`、`1mo` 和 `none`、`forward`、`backward`。默认日 K、前复权。含首尾日期的查询区间最多 10 年 |
| `/api/market/bars?code=000001.SH&interval=1w&from=2025-01-01&to=2025-12-31` | 概览指数及目录内的板块指数支持近 5 年，省略 `adjust`。周月线由日线聚合，按最后交易日标记。未完成周期、缺失交易日或量额缺失时检查 `partial` |
| `/api/market/sectors/heatmap?tag=industry` | 行业全榜，切换概念时使用 `cn_concept`，不附加历史收盘序列 |
| `/api/market/sectors/detail?tag=industry&code=881101.TI` | 返回指定板块的单条快照。分类必须与目录相符 |
| `/api/market/bars?code=881101.TI&interval=1mo&from=2025-01-01&to=2025-12-31` | 板块月 K，支持切换 `1d` 和 `1w` |

3. 退出登录后重复查询，业务码应为 `40100`。未登录时不会读取共享行情缓存。每个已登录用户每分钟最多请求 60 次，超出时返回 `50001`。
4. 核对同花顺同一时间点的样本，检查证券名称、昨收、涨跌幅、数据时点、成交量、成交额及复权口径。周月日期标记及当期是否收录需结合真实权限和样本验证。无分时端点。

### 板块排行

板块与指数概览独立请求。切换分类或排序时将页码重置为 1。调用时携带登录会话。

| 参数 | 默认值 | 可用值 |
| --- | --- | --- |
| `tag` | `industry` | 行业 `industry`、概念 `cn_concept` |
| `sort` | `changePct` | 涨跌幅 `changePct`、成交额 `turnover` |
| `order` | `desc` | 降序 `desc`、升序 `asc` |
| `page` | 1 | 1 至 999999，超出结果范围时返回空列表 |
| `size` | 10 | 1 至 10 |

- `data.total` 为当前可展示的板块总数，`unavailableCount` 为目录中未纳入当前列表的板块数。按分类全量排序，缺少排序值的行排在最后，同值按代码升序。快照更新后排名可能变化。
- 盘前可能只返回昨收。全类均无最新点位且存在昨收时，`data.previousCloseOnly=true`，按代码升序展示 `previousClose` 和走势，最新点位、涨跌幅及量额均为空。首批最新报价出现后自动恢复排行，仅纳入有最新点位的板块。
- `data.items[]` 包含 `thscode`、`name`、指数点位 `lastPrice`、涨跌幅 `changePct`、成交量 `volume`、成交额 `turnover`、批次时间 `snapshotTime` 和 `recentCloses`。小图按日期升序，历史不足时按实际条数展示，空数组时留空。量额保留上游原值。
- 板块目录按分类缓存 12 小时，只接受目录里的六位 `.TI` 指数。快照每批最多 200 个代码，整榜共享缓存。发生短时故障时最多回退至两分钟内的整榜，`data.stale=true`。前端应提示数据时效。原有个股和概览指数接口的查询范围不变。

### 自选股详情

- 顶部展示当日未复权快照。振幅按（最高价 − 最低价）÷ 昨收计算。昨收无效时不计算。K 线读数随十字线、周期、复权选项变化，日期旁的星号表示数据不完整。
- 登录后请求 `GET /api/market/valuation?code=600519.SH`。仅查询当前个股的[估值快照](https://fuyao.aicubes.cn/docs/api-reference/valuations/)，按代码缓存 5 分钟。市盈率取 `peTtm`，市净率取 `pbMrq`。估值时间与价格快照时间分开。缺项显示「—」，保留负值。
- 关注以来按最新快照相对本次加入价的涨跌幅展示，以上海自然日计算已关注天数，加入当日为 0 天。未校正除权除息或交易费用，不能用作账户收益率。没有加入价时不补历史价格。
- 个股日、周、月 K 分别读取 300、1260、3600 个自然日的历史，先计算再显示最近 60 根。均线窗口为 5、10、20、60。布林带使用 20 期均值及上下两倍总体标准差。MACD 使用 12、26、9，柱值为两倍 DIF 与 DEA 的差。KDJ 使用 9、3、3，初始 K 和 D 均为 50。RSI 使用 6、12、24 期 Wilder 平滑。缺失价格会中断计算，不足窗口的读数显示「—」。
- 运行 `npm test` 验证公式和边界。后端使用 `./mvnw test` 验证估值接口的登录校验、指数拒绝、字段与缓存。可单独运行 `./mvnw "-Dtest=FuyaoLiveIT#verifyStockDetails" test` 验证真实估值与历史长度。

### 资讯中心

登录后从顶部「资讯」进入。访客页面单独标明模拟资讯，不会访问上游。资讯接口复用行情的会话校验、限流及请求超时。

| 请求示例 | 返回与操作 |
| --- | --- |
| `/api/market/news?channel=flash` | A 股快讯。使用返回的 `nextCursor` 作为 `cursor` 加载历史。增量查询则同时传最新一条的 `seq` 作为 `cursor`、该条 `time` 作为 `since`，不改动历史游标 |
| `/api/market/news?channel=moves&date=2026-12-17` | 查询一天的 A 股异动，默认上海当天，可加 `code=600519.SH`。上游截断时展示提醒 |
| `/api/market/news?channel=notices` | 默认显示全市场公告快讯。加 `code=600519.SH` 获取个股正式公告，翻页时保留游标字符串精度 |
| `/api/market/news?channel=topics` | 热门深度专题，保留置顶顺序，继续请求时传 `cursor`。`label` 优先使用原生专题标签。`cover` 为同花顺 HTTPS 封面地址或空字符串 |
| `/api/market/news/cover?file=...&featured=false` | 登录后传专题封面文件名。缩略图最大宽度 360 像素，首图传 `featured=true` 时最大宽度 1080 像素。浏览器私有缓存与服务端内存缓存均为 12 小时。WebP 直接使用原图。压缩图不可用时回退到原图，缺图或原图加载失败时显示本地城市插画 |
| `/api/market/news/detail?kind=article&id=...` | 传快讯的 `detailId` 读取正文。个股正式公告使用 `kind=notice` 获取解读，解读可能为空，可通过列表中的原文链接阅读全文 |

快讯栏在工作日 09:15 至 11:30 和 13:00 至 15:00 每分钟增量更新，其他时间每 5 分钟更新。资讯定时器独立于交易日历，工作日节假日仍按上述时间执行。切换栏目、离开资讯页或隐藏浏览器标签页时暂停。其他栏目按需加载，可手动刷新。服务端快讯缓存 45 秒，异动 1 分钟，专题 5 分钟，个股公告 15 分钟，详情 6 小时。

参考[快讯](https://fuyao.aicubes.cn/docs/api-reference/news-flash/)、[资讯详情](https://fuyao.aicubes.cn/docs/api-reference/news-article-detail/)、[公告](https://fuyao.aicubes.cn/docs/api-reference/news-notice/)、[异动解读](https://fuyao.aicubes.cn/docs/api-reference/news-anomaly-analysis/)和[热门深度专题](https://fuyao.aicubes.cn/docs/api-reference/news-topics/)。

### 自选股行业标签

- 后端通过[同花顺个股反查接口](https://fuyao.aicubes.cn/docs/api-reference/a-share-index/)批量查询 `type=industry`，按完整股票代码缓存 12 小时。前端进入自选股、增删个股或手动刷新时查询，30 秒自动刷新不查询行业。
- 自选列表中的指数标为“指数”。个股代码下方显示行业标签，长名称可悬停查看或选中后在 K 线下方查看。无匹配或首次查询失败时显示“—”，行情报价独立加载。

### 自动刷新

- 上海时间 09:15 至 11:30、13:00 至 15:00 开启轮询，含开始时刻，不含结束时刻。行情概览、板块和自选报价每 30 秒刷新，K 线保留 5 分钟刷新间隔。
- 开始自动刷新前检查当天交易日历，页面内复用当天结果。午休、盘后、周末、日历确认的休市日和页面隐藏期间暂停行情轮询。恢复前台时重新判断时段，开盘后自动恢复。首次加载、切换标的和手动刷新不受休市限制。
- 日历暂不可用时，按工作日的上述时段刷新，5 分钟后重试日历。访客预览不轮询。

### 热力图与板块详情

- 列表、热力图和详情共用同一分类的快照缓存。热力图接口返回 `tag`、`total`、`unavailableCount`、`previousCloseOnly`、`stale` 和 `items`，不翻页，也不额外请求历史。详情沿用个股快照的 `Quote` 字段，昨收为 `prevPrice`，板块列表和热力图中为 `previousClose`。
- 页面默认打开列表。热力图按成交额从高到低展示前 10 或前 30 个有效板块，电脑默认前 30，窄屏默认前 10。仅有正成交额的板块占用面积。按涨跌幅绝对值的 1% 和 3% 分档，红涨绿跌，平盘和缺失值为灰色。盘前只有昨收时，可从列表查看历史。
- 点击列表行或热力图色块查看详情，按 Esc 返回。日、周、月 K 线共用指数聚合和缺失标识逻辑。只有目录内的行业或概念代码可按 `.TI` 查询 K 线，个股搜索、自选报价和复权规则保持不变。

### 返回值与故障处理

- 读取 `BaseResponse.code`。成功为 `0`，参数错误为 `40000`，标的不存在或不支持为 `40400`。上游数据未就绪、模块未启用、限流或故障使用 `50001` 及面向用户的提示。
- 快照 `snapshotTime` 是上游批次时间，毫秒单位。时间按上海时区处理。`changePct=1.74` 已表示 1.74%。股票成交量单位是股。价格或量额缺失时不要替换成零。
- 首次直接查报价时，名称索引在后台按页加载，股票 `name` 可能暂为空。可使用检索结果中的名称或完整代码。缓存仅在单个 Java 进程内共享。
- 休市快照缓存最长 5 分钟，跨开盘时间刷新。上游限流或暂时不可用时，只回退至抓取时间不足 2 分钟的快照并返回 `stale=true`。判断展示时效仍须检查原始数据时间。历史数据不提供过期回退。
- 仅在排查时开启 `com.hui.signaldeck.integration.fuyao` 的 DEBUG 日志查看上游路径、业务码和追踪号。不要启用 HTTP 请求头转储。密钥无效或权限不足会暂停对应路径 5 分钟，密钥更换后需重启后端。HTTP 429 或业务码 4001 会触发全局等待，禁止密集重试。

## 测试命令

在项目根目录执行。默认测试使用 H2 内存库与回环地址上的模拟同花顺 HTTP 服务，不依赖现有 MySQL、真实密钥或账户。测试覆盖实际用户注册、登录、退出及行情 MVC 链路、OpenAPI 路径、并发缓存、限流、网络失败和 K 线边界。

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```

单独执行以下命令才会调用真实同花顺 API。测试复用 `application-local.yml`，需在**运行 Maven 的进程环境**里设置 `FUYAO_API_KEY`。IDEA 的应用运行配置不会自动传递给外部终端。该测试仅查询数据，不写数据库，不输出密钥。它检查检索、代码表、交易日历、股票与指数快照、股票日周月历史和指数日线。无访问权限、缺少密钥或样本不完整时会失败。

```powershell
.\mvnw.cmd "-Dtest=FuyaoLiveIT" test
# 仅验证两类板块的目录、快照和首页日线
.\mvnw.cmd "-Dtest=FuyaoLiveIT#verifySectors" test
# 仅验证批量查询个股所属行业
.\mvnw.cmd "-Dtest=FuyaoLiveIT#verifyIndustries" test
# 仅验证资讯列表、增量刷新、正文、公告及解读、异动和专题
.\mvnw.cmd "-Dtest=FuyaoLiveIT#verifyNews" test
```

接口字段来源见[同花顺 API 总览](https://fuyao.aicubes.cn/docs/api-reference/overview/)、[股票行情](https://fuyao.aicubes.cn/docs/api-reference/prices/)与[指数行情](https://fuyao.aicubes.cn/docs/api-reference/a-share-index/)。
