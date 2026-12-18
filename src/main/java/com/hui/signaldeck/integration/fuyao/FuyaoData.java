package com.hui.signaldeck.integration.fuyao;

import java.math.BigDecimal;
import java.util.List;

/** 同花顺响应体中的 data 结构。保留上游字段名，业务层单独转换为网站的响应模型。 */
public final class FuyaoData {
    private FuyaoData() {}

    public record Page<T>(Long timestamp, List<T> item) {}
    public record Security(String thscode, String name, String asset_type) {}
    public record ValuationRow(String thscode, BigDecimal pe_ttm, BigDecimal pb_mrq) {}
    public record TradingDay(String date) {}
    public record IndexMember(String thscode, String name, String type) {}
    public record StockIndices(String thscode, List<IndexMember> index_list) {}

    public record Price(String thscode, BigDecimal last_price, BigDecimal price_change,
                        BigDecimal price_change_ratio_pct, BigDecimal prev_price,
                        BigDecimal open_price, BigDecimal high_price, BigDecimal low_price,
                        BigDecimal volume, BigDecimal turnover) {}

    /** 批量历史按标的分组。合法空组会保留代码并返回空数组，未知标的则可能整组省略。 */
    public record Group(String thscode, Long timestamp, List<Candle> item) {}
    public record Candle(Long date_ms, BigDecimal open_price, BigDecimal high_price,
                         BigDecimal low_price, BigDecimal close_price,
                         BigDecimal volume, BigDecimal turnover) {}
}
