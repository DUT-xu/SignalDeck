package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoData.Price;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;

import static com.hui.signaldeck.service.impl.MarketReference.invalid;

/** 板块目录决定可查询的指数代码。每个分类共享整榜快照，排序和分页只在内存中进行。 */
final class MarketSectors {
    private static final int BATCH = 200;
    private final FuyaoClient client;
    private final Clock clock;
    private final MarketHistory history;
    private final MarketReference reference;
    private final Predicate<Instant> fresh;
    private record Row(String name, Price price, Long timestamp) {}
    private record Board(List<Row> rows, int missing, Instant fetchedAt, boolean previousCloseOnly) {}
    private record Snapshot(Board board, boolean stale) {}
    private final Cache<String, Board> boards = Caffeine.newBuilder()
            .maximumSize(2).expireAfterWrite(Duration.ofMinutes(5)).build();

    MarketSectors(FuyaoClient client, Clock clock, MarketHistory history, MarketReference reference, Predicate<Instant> fresh) {
        this.client = client;
        this.clock = clock;
        this.history = history;
        this.reference = reference;
        this.fresh = fresh;
    }

    // 列表、热力图和详情共享分类缓存。按分类原子刷新，避免并发访问重复拉取整榜。
    private Snapshot snapshot(String tag) {
        if (!("industry".equals(tag) || "cn_concept".equals(tag))) throw invalid();
        Board board;
        boolean stale = false;
        try {
            board = boards.asMap().compute(tag, (key, old) ->
                    old != null && fresh.test(old.fetchedAt()) ? old : load(key));
        } catch (FuyaoFailure failure) {
            // 不用失败批次拼出错误的全榜排名。仅在短时故障时回退到上一次整榜。
            board = boards.getIfPresent(tag);
            if (!failure.canUseStale() || board == null
                    || !board.fetchedAt().isAfter(clock.instant().minusSeconds(120))) throw failure;
            stale = true;
        }
        return new Snapshot(board, stale);
    }

    SectorMap heatmap(String tag) {
        var snapshot = snapshot(tag);
        var board = snapshot.board();
        // 不为数百个板块逐一查历史，列表与热力图读取同一份整榜快照。
        var items = board.rows().stream().sorted(Comparator.comparing(r -> r.price().thscode()))
                .map(row -> sector(row, List.of())).toList();
        return new SectorMap(tag, items.size(), board.missing(), snapshot.stale(), board.previousCloseOnly(), items);
    }

    Quote detail(String tag, String code) {
        var symbol = code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
        if (!symbol.matches("[0-9]{6}\\.TI") || !reference.sectors(tag).containsKey(symbol)) throw invalid();
        var snapshot = snapshot(tag);
        var row = snapshot.board().rows().stream().filter(r -> symbol.equals(r.price().thscode()))
                .findFirst().orElseThrow(() -> new FuyaoFailure(3002));
        var p = row.price();
        // 只有昨收时保留参考点位，不能把当日涨跌与量额解释为零。
        boolean live = p.last_price() != null;
        return new Quote(symbol, row.name(), "a-share-index", p.last_price(), live ? p.price_change() : null,
                live ? p.price_change_ratio_pct() : null, p.prev_price(), live ? p.open_price() : null,
                live ? p.high_price() : null, live ? p.low_price() : null, live ? p.volume() : null,
                live ? p.turnover() : null, row.timestamp(), snapshot.stale(), List.of());
    }

    SectorPage rank(String tag, String sort, String order, int page, int size) {
        if (!("changePct".equals(sort) || "turnover".equals(sort))
                || !("asc".equals(order) || "desc".equals(order))
                || page < 1 || size < 1 || size > 10) throw invalid();
        var snapshot = snapshot(tag);
        var board = snapshot.board();
        // 先确定数值方向，再将缺值排到末尾。同值按代码排序，保证同一快照跨页时顺序稳定。
        Comparator<BigDecimal> direction = "asc".equals(order) ? Comparator.naturalOrder() : Comparator.reverseOrder();
        Comparator<Row> ranking = Comparator.comparing(row -> "turnover".equals(sort)
                ? row.price().turnover() : row.price().price_change_ratio_pct(), Comparator.nullsLast(direction));
        Comparator<Row> byCode = Comparator.comparing(row -> row.price().thscode());
        var rows = board.rows().stream().sorted(board.previousCloseOnly() ? byCode : ranking.thenComparing(byCode))
                .skip((page - 1L) * size).limit(size).toList();
        var lines = trends(rows);
        var items = rows.stream().map(row -> sector(row, lines.getOrDefault(row.price().thscode(), List.of()))).toList();
        return new SectorPage(tag, sort, order, page, size, board.rows().size(), board.missing(), snapshot.stale(),
                board.previousCloseOnly(), items);
    }

    private Sector sector(Row row, List<Close> closes) {
        Price p = row.price();
        boolean hasPrice = p.last_price() != null;
        return new Sector(p.thscode(), row.name(), p.last_price(), p.prev_price(),
                hasPrice ? p.price_change_ratio_pct() : null, hasPrice ? p.volume() : null,
                hasPrice ? p.turnover() : null, row.timestamp(), closes);
    }

    private Board load(String tag) {
        var names = reference.sectors(tag);
        var codes = List.copyOf(names.keySet());
        var rows = new HashMap<String,Row>();
        var previous = new HashMap<String,Row>();
        Instant started = clock.instant();
        // 限制 URL 长度，每行保留所在批次的数据时间。
        for (int i = 0; i < codes.size(); i += BATCH) {
            if (Thread.currentThread().isInterrupted()) throw FuyaoFailure.unavailable();
            var batch = codes.subList(i, Math.min(i + BATCH, codes.size()));
            var prices = client.snapshot(true, batch);
            for (Price p : prices.item()) {
                if (p.thscode() == null || !batch.contains(p.thscode())) continue;
                var row = new Row(names.get(p.thscode()), p, prices.timestamp());
                if (p.last_price() != null) rows.put(p.thscode(), row);
                else if (p.prev_price() != null) previous.put(p.thscode(), row);
            }
        }
        // 盘前快照可能只含昨收。全榜均未报价时保留昨收列表，开盘后绝不混用两种点位。
        var visible = rows.isEmpty() ? previous : rows;
        if (visible.isEmpty()) throw FuyaoFailure.unavailable();
        return new Board(List.copyOf(visible.values()), codes.size() - visible.size(), started, rows.isEmpty());
    }

    private Map<String,List<Close>> trends(List<Row> rows) {
        if (rows.isEmpty()) return Map.of();
        try {
            // 历史接口一次最多 10 个代码。固定代码顺序，使同一组板块反向排序仍能命中缓存。
            return history.sparklines(rows.stream().map(r -> r.price().thscode()).sorted().toList(), 20);
        } catch (FuyaoFailure ignored) {
            return Map.of();
        }
    }
}
