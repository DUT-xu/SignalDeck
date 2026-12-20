package com.hui.signaldeck.selection;

import com.hui.signaldeck.integration.fuyao.FuyaoData.Candle;
import java.util.*;
import java.util.stream.IntStream;

/** 输入为已按交易日升序对齐的 61 根前复权日线。百分比统一用百分点，排名前不舍入。 */
public record SelectionScore(double raw, Parts parts, Metrics metrics, List<String> reasons,
                             List<String> risks, List<String> invalidation, List<String> exclusions) {
    public record Parts(double trend, double relative, double activity, double liquidity, double protection) {}
    public record Metrics(double close, double ma20, double ma60, double previousMa20, double return20,
                          double relative20, double risingShare, double medianYi, double drawdown,
                          double deviation, double volumeRatio) {}

    private static double clip(double n) { return Math.max(0, Math.min(1, n)); }
    private static double mean(double[] a, int start, int end) {
        return Arrays.stream(a, start, end).average().orElseThrow();
    }

    public static SelectionScore calculate(List<Candle> bars, double benchmark) {
        if (bars.size() != 61) throw new IllegalArgumentException("需要连续 61 个交易日");
        double[] p = bars.stream().mapToDouble(c -> c.close_price().doubleValue()).toArray();
        double[] a = bars.stream().mapToDouble(c -> c.turnover().doubleValue()).toArray();
        double close = p[60], ma20 = mean(p, 41, 61), ma60 = mean(p, 1, 61), prior = mean(p, 36, 56);
        double change = (close / p[40] - 1) * 100, relative = change - benchmark;
        double peak = 0, drawdown = 0, rising = 0, total = 0;
        for (int i = 41; i <= 60; i++) {
            peak = Math.max(peak, p[i]);
            drawdown = Math.max(drawdown, (peak - p[i]) * 100 / peak);
            if (i >= 51) {
                total += a[i];
                rising += a[i] * (p[i] > p[i-1] ? 1 : p[i] == p[i-1] ? .5 : 0);
            }
        }
        double[] sorted = Arrays.stream(a, 41, 61).sorted().toArray();
        double median = (sorted[9] + sorted[10]) / 2e8;
        double ratio = bars.get(60).volume().doubleValue() /
                IntStream.range(55,60).mapToDouble(i -> bars.get(i).volume().doubleValue()).average().orElseThrow();
        double deviation = (close - ma20) * 100 / ma20;
        int trend = (close > ma20 ? 1 : 0) + (ma20 > ma60 ? 1 : 0) + (ma20 > prior ? 1 : 0);
        var parts = new Parts(trend, 2.5 * clip((relative + 10) / 20), 1.5 * rising / total,
                clip((median - .5) / 4.5), 2 * clip((15 - drawdown) / 10));
        double raw = trend + parts.relative + parts.activity + parts.liquidity + parts.protection;
        var metrics = new Metrics(close, ma20, ma60, prior, change, relative, rising / total, median, drawdown, deviation, ratio);
        var reasons = new ArrayList<String>();
        var risks = new ArrayList<String>();
        var invalidation = new ArrayList<String>();
        var exclusions = new ArrayList<String>();
        if (trend == 3) reasons.add("收盘高于二十日均线，中期均线上行且高于六十日均线");
        else if (ma20 > prior) reasons.add("二十日均线较五个交易日前上移");
        if (relative > 0) reasons.add(String.format(Locale.ROOT, "近20日领先行业 %.2f 个百分点", relative));
        if (rising > total / 2) reasons.add("近十日上涨日成交额占比过半，平盘按一半计入");
        if (reasons.size() < 3 && median > .5) reasons.add(String.format(Locale.ROOT,"近20日成交额中位数 %.2f 亿元", median));
        if (deviation > 15) exclusions.add("收盘高于二十日均线超过15%");
        if (drawdown >= 15) exclusions.add("近20日最大回撤达到或超过15%");
        if (deviation > 10) risks.add("收盘偏离二十日均线超过10%，需留意回落");
        if (ratio > 2 && close < p[59]) risks.add("放量下跌，成交量超过前五日均量两倍");
        if (relative > 0 && benchmark < 0) risks.add("行业同期下跌，相对领先仍可能出现亏损");
        risks.add(String.format(Locale.ROOT,"近20日最大收盘回撤 %.2f%%", drawdown));
        if (close > ma20) invalidation.add("收盘回到二十日均线或以下，趋势项将失去一分");
        if (relative > 0) invalidation.add("近二十日相对涨幅降至零或以下，行业领先依据失效");
        invalidation.add("滚动评分低于七分或触发风险过滤时退出候选");
        return new SelectionScore(raw, parts, metrics, reasons, risks, invalidation, exclusions);
    }
}
