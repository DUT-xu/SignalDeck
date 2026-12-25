package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.*;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Function;

import static com.hui.signaldeck.service.impl.MarketReference.*;

/** 查询并整理历史行情。个股直接使用上游周期，指数周线和月线由日线聚合。 */
final class MarketHistory {
    private final FuyaoClient client;
    private final Clock clock;
    private final MarketReference reference;
    private record Range(List<String> codes, String interval, String adjust, LocalDate from, LocalDate to) {}

    // 查询窗口大小差异很大，按 K 线条数计权。空结果也计入固定权重，限制缓存键数量。
    private static Cache<Range, Map<String,List<Candle>>> cache(Duration ttl) {
        return Caffeine.newBuilder().maximumWeight(100_000)
                .weigher((Range range, Map<String,List<Candle>> data) ->
                        10 + data.values().stream().mapToInt(List::size).sum())
                .expireAfterWrite(ttl).build();
    }

    private final Cache<Range, Map<String,List<Candle>>> live = cache(Duration.ofMinutes(5));
    private final Cache<Range, Map<String,List<Candle>>> past = cache(Duration.ofHours(6));

    MarketHistory(FuyaoClient client, Clock clock, MarketReference reference) {
        this.client = client;
        this.clock = clock;
        this.reference = reference;
    }

    private static LocalDate date(Candle c) {
        return Instant.ofEpochMilli(c.date_ms()).atZone(SHANGHAI).toLocalDate();
    }

    private static long midnight(LocalDate day) {
        return day.atStartOfDay(SHANGHAI).toInstant().toEpochMilli();
    }

    // 概览小图与截至今天的短期指数图共用十个市场指数近 90 个自然日的日线，避免首屏重复查历史。
    private Map<String,List<Candle>> recent(List<String> codes) {
        LocalDate today = LocalDate.now(clock);
        return read(new Range(codes, "1d", null, today.minusDays(90), today));
    }

    /** 先排除未收盘和缺收盘价的记录，再截取最近的交易日。数据不足时不补点。 */
    Map<String,List<Close>> sparklines(List<String> codes, int tradingDays) {
        var result = new HashMap<String,List<Close>>();
        for (var entry : recent(codes).entrySet()) {
            var points = entry.getValue().stream()
                    .filter(c -> c.close_price() != null && !unfinishedDay(date(c)))
                    .map(c -> new Close(c.date_ms(), c.close_price())).toList();
            result.put(entry.getKey(), points.subList(Math.max(0, points.size() - tradingDays), points.size()));
        }
        return result;
    }

    /**
     * 含当天的请求使用短缓存。把自然日闭区间转换为毫秒区间，查询当天时截到当前时刻。
     * 批量响应可能省略标的，须按完整代码匹配。每组再按上海交易日去重、排序。
     */
    Map<String,List<Candle>> selectionDays(List<String> codes, LocalDate from, LocalDate to) {
        String first = codes.get(0);
        return read(new Range(List.copyOf(codes), "1d", index(first) || first.endsWith(".TI") ? null : "forward", from, to));
    }

    private Map<String,List<Candle>> read(Range range) {
        boolean current = range.to().equals(LocalDate.now(clock));
        return (current ? live : past).get(range, r -> {
            long end = Math.min(clock.millis(), midnight(r.to().plusDays(1)) - 1);
            // 板块和十个市场指数都走指数历史接口，未复权。
            String first = r.codes().get(0);
            var groups = client.history(index(first) || first.endsWith(".TI"), r.codes(), r.interval(),
                    midnight(r.from()), end, r.adjust());
            var result = new HashMap<String,List<Candle>>();
            for (Group group : groups) {
                if (group.thscode() == null || !r.codes().contains(group.thscode())) continue;
                if (group.item() == null) throw FuyaoFailure.unavailable();
                var sorted = new TreeMap<LocalDate,Candle>();
                for (var c : group.item()) {
                    if (c == null || c.date_ms() == null) throw FuyaoFailure.unavailable();
                    LocalDate day = date(c);
                    if (!day.isBefore(r.from()) && !day.isAfter(r.to())) sorted.put(day, c);
                }
                result.put(group.thscode(), List.copyOf(sorted.values()));
            }
            return Map.copyOf(result);
        });
    }

    History bars(String raw, String interval, String from, String to, String adjust) {
        String normalized = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        boolean sector = normalized.matches("[0-9]{6}\\.TI");
        String symbol = sector ? normalized : code(raw);
        boolean isIndex = sector || index(symbol);
        if (!Set.of("1d","1w","1mo").contains(interval)) throw invalid();
        if (isIndex && adjust != null) throw invalid();
        if (!isIndex && adjust == null) adjust = "forward";
        if (!isIndex && !Set.of("none","forward","backward").contains(adjust)) throw invalid();
        LocalDate start, end;
        try {
            start = LocalDate.parse(from);
            end = LocalDate.parse(to);
        } catch (DateTimeParseException e) {
            throw invalid();
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate earliest = today.minusYears(5);
        // 上游要求非负毫秒值。上海时区 1970-01-01 零点仍在 Unix 纪元之前。
        if (start.isAfter(end) || end.isAfter(today) || start.isBefore(LocalDate.of(1970, 1, 2))
                || (isIndex ? start.isBefore(earliest) : !end.isBefore(start.plusYears(10)))) throw invalid();

        // 区间从周中或月中开始时，向前补足首个周期，避免把查询首日开盘价误作周/月开盘价。
        LocalDate queryStart = isIndex ? periodStart(start, interval) : start;
        if (isIndex && queryStart.isBefore(earliest)) queryStart = earliest;
        if (sector && !reference.knownSector(symbol)) throw invalid();
        // 十个市场指数的共享查询不含板块，短区间的板块 K 线也要按自身代码取数。
        boolean useRecent = index(symbol) && end.equals(today) && !queryStart.isBefore(today.minusDays(90));
        var rawData = useRecent ? recent(INDICES) : read(new Range(List.of(symbol), isIndex ? "1d" : interval,
                adjust, queryStart, end));
        // 缺组表示标的未匹配。存在但没有记录的组则正常返回空 K 线列表。
        if (!rawData.containsKey(symbol)) throw new FuyaoFailure(3001);
        var rows = rawData.get(symbol);
        List<Bar> bars = new ArrayList<>();
        // 个股直接使用上游指定周期的 K 线。市场指数和板块只取日线，周月线在本地聚合。
        boolean aggregate = isIndex && !"1d".equals(interval);
        if (aggregate && !rows.isEmpty()) {
            var days = reference.calendar();
            var buckets = new TreeMap<LocalDate, List<Candle>>();
            for (var row : rows) {
                if (date(row).isBefore(queryStart)) continue;
                buckets.computeIfAbsent(periodStart(date(row), interval), k -> new ArrayList<>()).add(row);
            }
            for (var entry : buckets.entrySet()) {
                var bucket = entry.getValue();
                LocalDate first = entry.getKey();
                LocalDate last = date(bucket.get(bucket.size() - 1));
                // 周期归属取最后一个实际交易日，补查的数据只能参与聚合。
                if (last.isBefore(start)) continue;
                LocalDate through = periodEnd(first, interval);
                // 无法取得交易日历时仍返回聚合结果，但不能确认周期完整，保守标记为 partial。
                boolean partial = first.isBefore(earliest) || through.isAfter(end) || unfinishedDay(last)
                        || days.isEmpty() || hasGaps(bucket, first, through, days.get());
                bars.add(combine(bucket, partial));
            }
        } else {
            for (var c : rows) {
                LocalDate day = date(c);
                if (!day.isBefore(start)) {
                    boolean partial = unfinishedDay(day) || periodEnd(day, interval).isAfter(end);
                    bars.add(combine(List.of(c), partial));
                }
            }
        }
        return new History(symbol, interval, adjust, bars, false);
    }

    private boolean unfinishedDay(LocalDate date) {
        return date.equals(LocalDate.now(clock)) && LocalTime.now(clock).isBefore(LocalTime.of(15,0));
    }

    /** 周线以周一的日期分组，使跨年但同属一周的交易日落在同一根 K 线上。 */
    private static LocalDate periodStart(LocalDate day, String interval) {
        return switch (interval) {
            case "1w" -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "1mo" -> day.withDayOfMonth(1);
            default -> day;
        };
    }

    private static LocalDate periodEnd(LocalDate day, String interval) {
        return switch (interval) {
            case "1w" -> periodStart(day, interval).plusDays(4);
            case "1mo" -> day.with(TemporalAdjusters.lastDayOfMonth());
            default -> day;
        };
    }

    /** 用交易日历判断缺数，节假日缩短的交易周无需补齐五条。条数相同时仍须核对日期。 */
    private static boolean hasGaps(List<Candle> rows, LocalDate from, LocalDate to, Set<LocalDate> trading) {
        long expected = from.datesUntil(to.plusDays(1)).filter(trading::contains).count();
        return expected != rows.size() || rows.stream().anyMatch(c -> !trading.contains(date(c)));
    }

    /** 成交量和成交额独立累加。任一天缺值时该项返回 null，避免低估周期总量。 */
    private static BigDecimal sum(List<Candle> candles, Function<Candle,BigDecimal> field) {
        BigDecimal total = BigDecimal.ZERO;
        for (var c : candles) {
            BigDecimal value = field.apply(c);
            if (value == null) return null;
            total = total.add(value);
        }
        return total;
    }

    /** 输入须按交易日升序排列。取首日开盘、末日收盘和全周期极值，以末日时间标记聚合线。 */
    private static Bar combine(List<Candle> rows, boolean partial) {
        var first = rows.get(0);
        var last = rows.get(rows.size() - 1);
        BigDecimal high = first.high_price(), low = first.low_price();
        for (var c : rows) {
            if (c.open_price() == null || c.close_price() == null || c.high_price() == null
                    || c.low_price() == null || c.volume() == null || c.turnover() == null) partial = true;
            high = high == null || c.high_price() == null ? null : high.max(c.high_price());
            low = low == null || c.low_price() == null ? null : low.min(c.low_price());
        }
        return new Bar(last.date_ms(), first.open_price(), high, low, last.close_price(),
                sum(rows, Candle::volume), sum(rows, Candle::turnover), partial);
    }
}
