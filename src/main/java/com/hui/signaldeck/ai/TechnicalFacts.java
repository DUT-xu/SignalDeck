package com.hui.signaldeck.ai;

import com.hui.signaldeck.model.vo.market.MarketViews.*;
import com.hui.signaldeck.service.MarketService;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** 指标在服务端计算，只发送摘要给模型。所有价差使用同一周期的前复权价格。 */
@Component
public class TechnicalFacts {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final MarketService market;

    public TechnicalFacts(MarketService market) { this.market = market; }

    private static String date(long ms) { return Instant.ofEpochMilli(ms).atZone(ZONE).toLocalDate().toString(); }

    // 图表与指标使用同一段连续历史。保留预热数据，前端计算均线后只显示末尾 60 根。
    public record Candle(String date, BigDecimal open, BigDecimal close, BigDecimal low, BigDecimal high, BigDecimal volume) {}
    public record Report(Map<String, Object> summary, Map<String, List<Candle>> charts) {
        // 名称、快照文本、原始 K 线及任何新增字符串字段都不自动进入模型。
        Map<String,Object> modelFacts(String code) {
            Map<String,Object> result = new LinkedHashMap<>();
            result.put("标的", code);
            for (String period : List.of("日线","周线","月线")) {
                if (!(summary.get(period) instanceof Map<?,?> metrics)) {
                    result.put(period,"暂无可用数据");
                    continue;
                }
                Map<String,Object> safe = new LinkedHashMap<>();
                metrics.forEach((key, value) -> {
                    if (!(key instanceof String label) || value == null) return;
                    if (FactCheck.technicalUnit(label) != null) {
                        if (!(value instanceof Number)) throw new ModelInput.InvalidFacts();
                        safe.put(label,value);
                    } else if (Set.of("截至","近20期最高日期","近20期最低日期").contains(label)) {
                        if (!(value instanceof String date) || !SelectionNarrative.validDate(date))
                            throw new ModelInput.InvalidFacts();
                        safe.put(label,date);
                    }
                });
                result.put(period,safe);
            }
            return result;
        }
    }
    record Period(Map<String, Object> metrics, List<Candle> candles) {}

    public Report collect(String code) {
        var stock = market.search(code.substring(0, 6), 20).stream()
                .filter(s -> code.equals(s.thscode()) && "a-share".equals(s.assetType())).findFirst().orElseThrow();
        LocalDate today = LocalDate.now(ZONE);
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, List<Candle>> charts = new LinkedHashMap<>();
        result.put("标的", stock.name() + " " + code);
        result.put("分析日期", today.toString());
        result.put("口径", "前复权，排除标为未完成的K线，价格单位元；高低点仅为历史观察区间");
        for (String interval : List.of("1d", "1w", "1mo")) {
            boolean daily = interval.equals("1d");
            boolean weekly = interval.equals("1w");
            String label = daily ? "日线" : weekly ? "周线" : "月线";
            LocalDate start = daily ? today.minusDays(330) : today.minusYears(weekly ? 3 : 8);
            try {
                var period = period(code, interval, start, today);
                result.put(label, period.metrics());
                charts.put(label, period.candles());
            } catch (RuntimeException ex) {
                if (daily) throw ex;
                result.put(label, "暂无可用数据");
            }
        }
        try {
            var quote = market.quotes(code).items().stream().filter(q -> code.equals(q.thscode())).findFirst().orElseThrow();
            var snapshot = new LinkedHashMap<String, Object>();
            snapshot.put("最新价", quote.lastPrice());
            snapshot.put("涨跌幅%", quote.changePct());
            snapshot.put("时间", quote.snapshotTime() == null ? null :
                    Instant.ofEpochMilli(quote.snapshotTime()).atZone(ZONE).toLocalDateTime().toString());
            snapshot.put("故障回退", quote.stale());
            result.put("未复权快照", snapshot);
        } catch (RuntimeException ex) {
            result.put("未复权快照", "暂不可用");
        }
        return new Report(result, charts);
    }

    private Period period(String code, String interval, LocalDate start, LocalDate end) {
        if (Thread.currentThread().isInterrupted()) throw new IllegalStateException();
        var history = market.bars(code, interval, start.toString(), end.toString(), "forward");
        if (!code.equals(history.thscode()) || !interval.equals(history.interval())
                || !"forward".equals(history.adjust()) || history.stale()) throw new IllegalStateException();
        return calculate(history.bars());
    }

    static Period calculate(List<Bar> source) {
        // 遇到价格缺口从下一根重新预热，不能把缺失的收盘价当零，也不跨缺口计算动能。
        List<Bar> bars = new ArrayList<>();
        for (Bar b : source) {
            if (b.partial()) continue;
            if (b.close() == null || b.high() == null || b.low() == null || b.close().signum() <= 0
                    || b.low().compareTo(b.high()) > 0) bars.clear();
            else bars.add(b);
        }
        int n = bars.size();
        if (n < 2) throw new IllegalArgumentException();
        var out = new LinkedHashMap<String, Object>();
        Bar last = bars.get(n - 1);
        out.put("截至", date(last.dateMs()));
        out.put("有效根数", n);
        out.put("开", last.open());
        out.put("高", last.high());
        out.put("低", last.low());
        out.put("收", last.close());
        out.put("成交量股", last.volume());
        out.put("成交额元", last.turnover());
        double[] c = bars.stream().mapToDouble(b -> b.close().doubleValue()).toArray();
        double close = c[n - 1];
        for (int p : new int[]{5, 10, 20, 60}) {
            if (n > p) put(out, "近" + p + "期涨跌幅%", (close / c[n - p - 1] - 1) * 100);
            if (n < p) continue;
            double avg = Arrays.stream(c, n - p, n).average().orElseThrow();
            put(out, "MA" + p, avg);
            if (p == 20 || p == 60) {
                var window = bars.subList(n - p, n);
                var high = window.stream().max(Comparator.comparing(Bar::high)).orElseThrow();
                var low = window.stream().min(Comparator.comparing(Bar::low)).orElseThrow();
                out.put("近" + p + "期最高", high.high());
                out.put("近" + p + "期最低", low.low());
                if (p == 20) {
                    out.put("近20期最高日期", date(high.dateMs()));
                    out.put("近20期最低日期", date(low.dateMs()));
                }
            }
            if (p == 20) {
                double width = 2 * Math.sqrt(Arrays.stream(c, n - p, n).map(v -> (v - avg) * (v - avg)).average().orElseThrow());
                put(out, "BOLL上轨", avg + width);
                put(out, "BOLL下轨", avg - width);
            }
        }
        if (n >= 6 && last.volume() != null) {
            var prior = bars.subList(n - 6, n - 1);
            if (prior.stream().allMatch(b -> b.volume() != null)) {
                double mean = prior.stream().mapToDouble(b -> b.volume().doubleValue()).average().orElseThrow();
                if (mean > 0) put(out, "成交量相对前5期均量倍数", last.volume().doubleValue() / mean);
            }
        }
        double fast = c[0], slow = c[0], dea = 0, gain = 0, loss = 0, k = 50, d = 50;
        for (int i = 1; i < n; i++) {
            fast += (c[i] - fast) * 2 / 13;
            slow += (c[i] - slow) * 2 / 27;
            dea += (fast - slow - dea) * 2 / 10;
            double delta = c[i] - c[i - 1];
            // RSI 先累计 14 次价差，往后按 Wilder 平滑，分子分母都保留 14 倍比例。
            gain = (i <= 14 ? gain : gain * 13 / 14) + Math.max(delta, 0);
            loss = (i <= 14 ? loss : loss * 13 / 14) + Math.max(-delta, 0);
            if (i >= 8) {
                var window = bars.subList(i - 8, i + 1);
                double high = window.stream().mapToDouble(b -> b.high().doubleValue()).max().orElseThrow();
                double low = window.stream().mapToDouble(b -> b.low().doubleValue()).min().orElseThrow();
                double rsv = high == low ? 50 : (c[i] - low) * 100 / (high - low);
                k = (2 * k + rsv) / 3;
                d = (2 * d + k) / 3;
            }
        }
        if (n >= 9) {
            put(out, "K", k);
            put(out, "D", d);
            put(out, "J", 3 * k - 2 * d);
        }
        if (n >= 15) put(out, "RSI14", gain + loss == 0 ? 50 : 100 * gain / (gain + loss));
        if (n >= 34) {
            put(out, "DIF", fast - slow);
            put(out, "DEA", dea);
            put(out, "MACD柱", 2 * (fast - slow - dea));
        }
        var candles = bars.stream().map(b -> new Candle(date(b.dateMs()), b.open(), b.close(),
                b.low(), b.high(), b.volume())).toList();
        return new Period(out, candles);
    }

    private static void put(Map<String, Object> out, String key, double value) {
        if (Double.isFinite(value)) out.put(key, Math.round(value * 10000) / 10000.0);
    }
}
