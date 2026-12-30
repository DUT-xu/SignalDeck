package com.hui.signaldeck.model.vo.market;

import java.math.BigDecimal;
import java.util.List;

/** 网站行情响应模型。所有时间戳均为 Unix 毫秒值，缺失的数值保留 null。 */
public final class MarketViews {
    private MarketViews() {}

    /** thscode 用于查询和关联数据，ticker 仅为展示用的六位代码。 */
    public record Instrument(String thscode, String ticker, String name, String exchange, String assetType) {}

    public record Close(long dateMs, BigDecimal close) {}
    public record Valuation(String thscode, BigDecimal peTtm, BigDecimal pbMrq, Long timestamp) {}

    /**
     * changePct 已是百分数，例如 1.74 代表上涨 1.74%。个股价格单位为元，指数为点。
     * snapshotTime 是上游整批快照的数据时间，不能当作每只股票的最后成交时间。
     * stale 表示本次请求因上游异常回退到旧快照，recentCloses 仅在市场概览中填充。
     */
    public record Quote(String thscode, String name, String assetType,
                        BigDecimal lastPrice, BigDecimal change, BigDecimal changePct,
                        BigDecimal prevPrice, BigDecimal open, BigDecimal high, BigDecimal low,
                        BigDecimal volume, BigDecimal turnover, Long snapshotTime,
                        boolean stale, List<Close> recentCloses) {}

    /** 批量查询允许部分成功。unavailableCodes 中的代码无可用报价，不能按零价格处理。 */
    public record Quotes(List<Quote> items, List<String> unavailableCodes) {}

    public record Constituent(String thscode, String name, BigDecimal lastPrice, BigDecimal changePct,
                              BigDecimal turnover, long snapshotTime) {}

    /** total 为去重后的成分数，涨平跌三项之和为同一交易日期有有效报价的数量。 */
    public record IndexBoard(String code, int total, int up, int flat, int down, long snapshotTime, boolean stale,
                             List<Constituent> active, List<Constituent> gainers, List<Constituent> losers) {}

    /** total 是可展示的板块数。previousCloseOnly 为真时仅按代码展示昨收，不参与当日排名。 */
    public record SectorPage(String tag, String sort, String order, int page, int size,
                             int total, int unavailableCount, boolean stale, boolean previousCloseOnly,
                             List<Sector> items) {}

    /** 热力图返回整个分类的快照，不附带日线。面积和颜色分别使用成交额与涨跌幅。 */
    public record SectorMap(String tag, int total, int unavailableCount, boolean stale,
                            boolean previousCloseOnly, List<Sector> items) {}

    /** lastPrice 为指数点位，changePct 为百分数。走势为空时仍可独立展示快照。 */
    public record Sector(String thscode, String name, BigDecimal lastPrice, BigDecimal previousClose, BigDecimal changePct,
                         BigDecimal volume, BigDecimal turnover, Long snapshotTime, List<Close> recentCloses) {}

    /** 指数聚合线的 dateMs 取最后一条日线的时间，partial 标记周期尚未结束或数据可能不完整。 */
    public record Bar(long dateMs, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                      BigDecimal volume, BigDecimal turnover, boolean partial) {}

    public record History(String thscode, String interval, String adjust, List<Bar> bars, boolean stale) {}

    /** id 用于列表去重，seq 保留原始分页精度，detailId 仅用于站内详情请求。 */
    public record NewsItem(String id, String title, String summary, Long time, String url,
                           String seq, String detailId, String label, boolean important, String cover) {}
    /** nextCursor 由对应栏目解释，客户端应原样回传。truncated 表示上游截断结果，不代表有下一页。 */
    public record NewsPage(List<NewsItem> items, String nextCursor, boolean truncated) {}
    /** content 可能包含上游 HTML，展示前需提取纯文本。公告解读不等同于公告原文。 */
    public record NewsDetail(String title, String source, String content) {}
}
