# SignalDeck｜同花顺 A 股行情后端接入方案

**待确认 · 2026-12-17 · 仅覆盖 Java 后端**

建议在现有 Spring Boot 应用内增加只读行情模块。由后端统一调用同花顺 REST API，完成鉴权、合并请求、短时缓存和字段转换。首版以**三大指数快照、股票搜索、自选股报价、日周月 K 线**为目标。默认展示日 K，先不提供真实分时线。

本方案已核对[同花顺金融数据 API 总览](https://fuyao.aicubes.cn/docs/api-reference/overview/)与项目代码。尚未使用账户密钥实测，接口权限、数据延迟和可展示范围仍需在接入阶段验证。文中本地 URL、参数上限和缓存时间均为设计建议。

## 1. 需要确认的选择

| 决策 | 建议 | 对使用者的影响 |
| --- | --- | --- |
| 访问范围 | 首版仅供已登录用户查询真实行情。访客保留现有模拟预览 | 预览不消耗行情额度，真实查询沿用网站 Session |
| 时效 | 按需拉取最新快照，交易时段建议 15 秒缓存，返回数据时间 | 可以说明行情截至何时，不承诺逐笔实时或固定延迟 |
| 图表 | 个股默认前复权，指数不复权。首页默认日 K，指数概览小图用最近 30 个已完成交易日收盘价 | 小图悬停提示实际交易日数，与当日分时区分 |
| 部署 | 单实例使用有容量限制的 Caffeine 缓存，暂不建行情表、不引入 Redis 服务 | 重启后按需重新取数，不保存长期历史副本 |

**接入前提**：按[快速开始](https://fuyao.aicubes.cn/docs/quickstart/)在 [API Key 管理](https://fuyao.aicubes.cn/admin/)签发应用专用密钥，分别验证股票、指数、元信息和交易日历权限。正式对外展示前，需向提供方核实账户是否允许向网站用户展示、缓存及再分发行情，是否要求署名或延迟标识。登录限制本身不能代替数据授权。未确认前仅在允许的开发范围内联调。

## 2. 首页需求与上游能力

以下均为同花顺的 HTTP GET 路径，基址为 `https://fuyao.aicubes.cn`。表中列出首版会用到的接口。

| 首页需要的数据 | 上游路径 | 请求与限制 |
| --- | --- | --- |
| 三大指数 | [指数快照](https://fuyao.aicubes.cn/docs/api-reference/a-share-index/) · `/api/a-share-index/prices/snapshot` | 必传 `thscodes=000001.SH,399001.SZ,399006.SZ`，一次获取上证指数、深证成指、创业板指 |
| 自选股行情 | [股票快照](https://fuyao.aicubes.cn/docs/api-reference/prices/) · `/api/a-share/prices/snapshot` | 例 `thscodes=600519.SH,300750.SZ`。省略代码会进入全市场分页模式，空列表必须在本地短路 |
| 名称或代码搜索 | [标的检索](https://fuyao.aicubes.cn/docs/api-reference/ticker-search/) · `/api/meta/tickers/search` | `q=茅台&asset_type=a-share,a-share-index&limit=10`，官方上限 50。仅保留股票和首版支持的交易所指数 |
| 证券名称补全 | [标的列表](https://fuyao.aicubes.cn/docs/api-reference/ticker-list/) · `/api/meta/tickers/list` | 快照没有中文名。按 `asset_type=a-share`、`limit=1000` 和 `offset` 逐页建立名称索引，末页不足 1000 条结束。三大指数用固定映射 |
| 个股日、周、月 K | [股票批量历史](https://fuyao.aicubes.cn/docs/api-reference/prices/#historical-batch) · `/api/a-share/prices/historical-batch` | `thscodes`、`interval=1d/1w/1mo`、`start`、`end`，跨度最多 10 年。显式传 `adjust=forward/none/backward` |
| 指数日 K 与小图 | [指数批量历史](https://fuyao.aicubes.cn/docs/api-reference/a-share-index/#historical-batch) · `/api/a-share-index/prices/historical-batch` | 仅 `interval=1d`，不传 `adjust`。最早为上海时区查询日往前 5 年的当地零点 |
| 交易日判断 | [交易日历](https://fuyao.aicubes.cn/docs/api-reference/calendar/) · `/api/a-share/calendar/trading-days` | `start_date` 和 `end_date` 成对传入，格式 `yyyyMMdd`，含首尾。用于区分休市、缺数与未完成周期 |

### 两个容易误接的地方

1. **个股周、月线选批量接口。** 个股单标的 `historical` 文档只列日线，批量接口支持周线和月线。查单只也可向批量接口传一个完整代码。股票和指数批量历史均按去重前最多 10 项计数，快照与历史的限制应分开配置。
2. **首版不接分钟分时。** [高频动向](https://fuyao.aicubes.cn/docs/api-reference/high-frequency/)标明暂未开放外部接入，且其分时字段是高频动向指标。当前核对的公开行情端点没有提供完整的当日分钟成交价序列。快照轮询会漏掉服务启动前及间断期间的记录，不能标为完整分时。后续取得授权的分钟行情源后再扩展。

## 3. 项目内如何接入

项目使用 Java 17、Spring Boot 4.2.0、Spring MVC。建议采用 Spring `RestClient` 同步请求，在实现阶段检查现有类路径，按需补充 Boot 管理的 `spring-boot-starter-restclient` 和 Caffeine。行情调用与现有 MVC 风格一致，无需单独部署采集服务。

```text
GET /api/market/...
    → MarketController   检查 Session、请求参数及本地访问频率
    → MarketService      查缓存、按标的类型分组、补名称、聚合指数周月线
    → FuyaoClient        固定域名、拼接白名单路径、附加密钥、解析响应
    → 同花顺 REST API
```

建议沿用 `com.hui.signaldeck` 下的包结构。控制器放在 `controller`，服务放在 `service` 和 `service.impl`，上游数据对象、HTTP 客户端和配置放在 `integration.fuyao`，对外返回对象放在 `model.vo.market`。上游对象与对外对象分离，后续切换数据源时保留本地契约。

- 复用 `@AuthCheck` 无角色参数模式。现有 `AuthInterceptor` 会先调用 `getLoginUser`，应在读取共享缓存前完成登录校验。额外按用户限频，不能只靠登录保护上游额度。
- 复用 `BaseResponse<T>`、`ResultUtils` 和全局异常处理。后端的 `context-path` 已是 `/api`，控制器只写 `@RequestMapping("/market")`。
- 仅从服务端环境变量 `FUYAO_API_KEY` 注入密钥，开发时可在 IDEA 本地运行配置中设置。不给浏览器下发密钥，不放入 Git、URL、Knife4j 示例、日志或异常响应。禁止透传网站 Cookie 和任意目标 URL。
- 建议用 `FUYAO_ENABLED` 控制模块开关，默认关闭。未启用或缺少密钥时只让行情功能不可用，原有注册、登录和用户管理可正常启动。

**线上的调用形式示意**（仅展示占位符）

```http
GET /api/a-share/prices/snapshot?thscodes=600519.SH,300750.SZ HTTP/1.1
Host: fuyao.aicubes.cn
X-api-key: <服务端注入>
Accept: application/json
```

## 4. 拟提供的本地 API

示例均为待实现的 GET 请求，端口沿用 `8123`。首版支持 A 股个股及首页三大指数。当前自选股列表仍由浏览器保存，后端只按请求中的代码查询，不新增自选股持久化。

| URL 示例 | 返回内容 |
| --- | --- |
| `/api/market/overview` | 固定顺序的三大指数快照，每项可附带 `recentCloses`，包含最近 30 条已完成日线的日期及收盘价。小图获取失败不影响快照 |
| `/api/market/search?q=平安&limit=10` | 返回 `thscode, ticker, name, exchange, assetType`。关键词去空白，长度 1 至 40，限制结果 1 至 20 条 |
| `/api/market/quotes?codes=600519.SH,300750.SZ` | 批量报价，单次最多 20 个原始代码。去重后按首次出现顺序返回，混合查询按股票和指数分别调用上游 |
| `/api/market/bars?code=600519.SH&interval=1d&from=2026-01-01&to=2026-11-30&adjust=forward` | 按时间升序的 OHLC、成交量和成交额。单次一个标的，周期可选 `1d`、`1w`、`1mo`。指数请求省略复权参数 |

**唯一标识。** 目前模拟行情用六位代码，接入真实数据后必须保留完整 `thscode` 和资产类型。例如 `000001.SH` 是上证指数，`000001.SZ` 是平安银行。允许搜索框输入六位数字，行情接口只接收经过代码表或检索结果确认的完整代码。遇到歧义返回候选，不按首位数字猜测。后续迁移旧自选股时也遵循此规则。

**报价响应示例**（数值只用于说明格式）

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "items": [
      {
        "thscode": "600519.SH",
        "name": "贵州茅台",
        "assetType": "a-share",
        "lastPrice": 1500.00,
        "change": 15.00,
        "changePct": 1.0101,
        "volume": 1200000,
        "turnover": 1800000000,
        "snapshotTime": 1784275991000,
        "stale": false
      }
    ],
    "unavailableCodes": []
  }
}
```

## 5. 数据转换与正确性

| 上游字段 | 本地处理 |
| --- | --- |
| `last_price`、`price_change`、`price_change_ratio_pct` | 映射到 `lastPrice`、`change`、`changePct`。百分比值直接传递，1.74 表示上涨 1.74%，不再乘 100 |
| `prev_price`、`open_price`、`high_price`、`low_price` | 对应昨收、开盘、最高、最低。个股价格以人民币元计，指数以点计。Java 端用 `BigDecimal`，展示前不提前舍入 |
| `volume`、`turnover` | 保留上游单位，个股为股和元。空值保留 `null`，不填零，不擅自换算为手或万元 |
| 快照 `data.timestamp` | 返回 `snapshotTime`，表示该批最新有效时间，不代表每只股票的最后成交时间。另记本地抓取时间判断缓存年龄，不能拿当前时间覆盖数据时间 |
| 批量历史 `data.item[].item[]` | 按外层 `thscode` 找到目标组，再读取内层 `date_ms`、开高低收、量额。历史接口返回 `thscode, interval, adjust, bars, stale`，单根使用 `dateMs, open, high, low, close, volume, turnover, partial` |
| 空组或缺组 | 批量历史成功时仍可能省略无效标的。按完整代码核对返回集合，不能按数组下标对齐。合法空组按暂无记录返回，缺组单列，不伪造停牌或零涨跌 |

**时间与聚合规则**

1. 本地 `from/to` 采用上海自然日，包含首尾。通过 `ZoneId.of("Asia/Shanghai")` 转为毫秒级时间戳。校验日期有序、结束日期不晚于今天、范围在对应端点许可内。查询当日截止到当前时间，核对返回的首尾交易日。
2. 指数周 K 按周一所在自然周分组，月 K 按年月分组。先按交易日排序去重，每组取首开、最高、最低、末收，量额求和，日期取最后一个实际交易日。某项有缺失则该项不输出错误合计。
3. 聚合时向前补到周期起点，在可查询范围内取足日线，再按周期末交易日筛选。遇到历史边界、仍在交易或日线缺失时标记 `partial=true`。允许节假日缩短交易周，不补虚拟 K 线。个股直接采用上游批量历史结果，需联调核实周月日期标记及当期是否收录。
4. 缓存键区分标的、周期、日期范围与复权方式。前复权历史值可能变化，避免把不同抓取日期、不同复权口径的片段直接拼接。

## 6. 调用量、失败处理与用户提示

**首屏请求预算。** 在代码表、交易日历已就绪，行情缓存未命中的情况下，三指数概览用一次指数快照和一次指数批量日线，五只自选股用一次股票快照。若主图的指数和日期范围已包含在该批日线中，复用这批数据，否则再补一次历史查询。预计共 3 至 4 次上游请求。后续刷新快照时不重复刷新历史图，多个用户查询相同数据时合并并发请求。

| 查询类别 | 建议缓存策略 |
| --- | --- |
| 报价 | 按完整代码缓存，将本次缺失标的按资产类型合并请求。交易时段 15 秒，休市期间 5 分钟，开盘时失效。日历异常时按短缓存处理 |
| 历史 | 包含当日的查询 5 分钟，已结束区间 6 小时。按范围限制缓存权重，避免大量不同日期组合占满内存 |
| 名称与交易日历 | 每日更新一次，后台构建完成后整体替换。首次名称缺失可先返回完整代码和空名称，避免每只股票同步补一次查询 |
| 搜索 | 按规范化关键词、类型和返回条数缓存 5 分钟，设置容量上限。多实例部署后再评估共享缓存和全局限流 |

[官方通用约定](https://fuyao.aicubes.cn/docs/api-reference/overview/)说明当前不限制累计次数，但会动态限流。上面的缓存周期是本项目初始值，需结合实测更新频率、账号权限和允许的缓存范围调整。建议先将上游并发限制为 2，连接超时 2 秒、读取超时 4 秒，限制单次业务请求总耗时。首版不在用户请求内自动反复重试。

上游同时判断 HTTP 状态、响应中的 `code` 和 `data` 结构。HTTP 200 也可能表示业务失败。

| 情形 | 后端行为 |
| --- | --- |
| HTTP 429 或 `4001` | 即使没有 JSON 也按限流处理。暂停新请求，优先遵循可用的 `Retry-After`，否则从 30 秒开始退避并加随机抖动 |
| `2001/2003` | 密钥或权限异常，停止对应能力重试并告警。不给用户返回密钥错误，也不清除网站登录态 |
| `1001–1004` | 本地可预判的非法输入返回现有 `40000`。合法输入被上游拒绝时记录契约差异，避免把内部参数原样返回 |
| `3001/3004` 或 `3002` | 前两者提示标的不存在或暂不支持，后者表示数据暂未就绪。区分搜索无结果与行情暂缺 |
| 超时、HTTP 5xx、`5001–5003`、解析失败 | 仅在允许缓存的前提下，快照可回退至最近 2 分钟内成功抓取的同标的数据，带原时间和 `stale=true`。无可用数据时返回通用错误 |

部分标的成功时，返回可用项和 `unavailableCodes`。整批依赖故障且无法回退时，使用本地 `50001` 和“行情暂时不可用，请稍后重试。”。任何情况下均不使用模拟价格填补真实响应。内部只记录接口名、耗时、标的数量、HTTP 状态、上游业务码及 `request_id`，不记录密钥、Cookie、原始请求头和完整响应。

## 7. 确认后的实施与验收

| 顺序 | 工作 | 通过条件 |
| --- | --- | --- |
| 1. 最小链路 | 用开发密钥在[官方调试页](https://fuyao.aicubes.cn/playground/)或受控后端分别验证股票和指数快照、检索、交易日历及批量历史 | 记录各能力是否获权、真实字段、时间戳变化和延迟。用 `000001.SH`、`000001.SZ` 核验同码消歧，确认创业板指代码可用 |
| 2. 实现报价 | 配置与客户端、登录校验、名称索引、搜索、快照和统一异常 | 同一请求可查股票与指数，报价与官方同一批次结果一致。未登录返回 `40100`，不触发上游调用 |
| 3. 实现历史 | 个股原生日周月、指数日线与本地周月聚合 | 校验跨年周、节假日、未完成周期、日期边界、前复权与不复权。与手算 OHLC 及量额对比 |
| 4. 故障与交付 | 自动化测试使用固定样本及模拟 HTTP 服务，登录后通过 [Knife4j](http://localhost:8123/api/doc.html) 验收本地接口 | 覆盖 429 非 JSON、HTTP 200 业务错误、权限不足、缺组、超时和数据过期。并发同标的请求不会重复打满上游，用户响应无技术细节或密钥 |

**本轮边界**：仅输出此方案。确认后再进入后端实施。前端替换模拟数据、用户自选股云同步、盘中分钟行情、资讯、交易和策略分析均不在本轮开发范围内。
