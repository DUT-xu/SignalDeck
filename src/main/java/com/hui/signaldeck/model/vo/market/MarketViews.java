package com.hui.signaldeck.model.vo.market;

import java.math.BigDecimal;
import java.util.List;

/** 网站行情响应模型。所有时间戳均为 Unix 毫秒值，缺失的数值保留 null。 */
public final class MarketViews {
    private MarketViews() {}

    /** thscode 用于查询和关联数据，ticker 仅为展示用的六位代码。 */
    public record Instrument(String thscode, String ticker, String name, String exchange, String assetType) {}

    public record Close(long dateMs, BigDecimal close) {}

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

    /** 指数聚合线的 dateMs 取最后一条日线的时间，partial 标记周期尚未结束或数据可能不完整。 */
    public record Bar(long dateMs, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                      BigDecimal volume, BigDecimal turnover, boolean partial) {}

    public record History(String thscode, String interval, String adjust, List<Bar> bars, boolean stale) {}
}
