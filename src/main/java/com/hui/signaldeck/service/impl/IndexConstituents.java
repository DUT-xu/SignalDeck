package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.Constituent;
import com.hui.signaldeck.model.vo.market.MarketViews.IndexBoard;

import java.time.*;
import java.util.*;
import java.util.function.Predicate;

import static com.hui.signaldeck.service.impl.MarketReference.*;

/** 成分接口不含指数权重。将成交活跃、上涨和下跌分别排名，避免把涨幅误作指数贡献。 */
final class IndexConstituents {
    private static final Set<String> SUPPORTED = Set.of(
            "000016.SH", "000300.SH", "000905.SH", "000852.SH", "000688.SH", "399673.SZ");
    private static final int BATCH = 200;
    private final FuyaoClient client;
    private final Clock clock;
    private final MarketReference reference;
    private final Predicate<Instant> fresh;
    private record ListKey(String code, LocalDate date) {}
    private record Cached(Instant fetchedAt, IndexBoard board) {}
    private final Cache<ListKey, List<String>> members = Caffeine.newBuilder()
            .maximumSize(6).expireAfterWrite(Duration.ofHours(1)).build();
    private final Cache<String, Cached> boards = Caffeine.newBuilder()
            .maximumSize(6).expireAfterWrite(Duration.ofMinutes(5)).build();

    IndexConstituents(FuyaoClient client, Clock clock, MarketReference reference, Predicate<Instant> fresh) {
        this.client = client;
        this.clock = clock;
        this.reference = reference;
        this.fresh = fresh;
    }

    IndexBoard board(String raw) {
        String symbol = code(raw);
        if (!SUPPORTED.contains(symbol)) throw invalid();
        try {
            return boards.asMap().compute(symbol, (key, old) ->
                    old != null && fresh.test(old.fetchedAt()) ? old : new Cached(clock.instant(), load(key))).board();
        } catch (FuyaoFailure failure) {
            // 批量查询失败时只能回退整榜，不将上一轮的部分行情混入新榜。
            var old = boards.getIfPresent(symbol);
            if (!failure.canUseStale() || old == null ||
                    !old.fetchedAt().isAfter(clock.instant().minusSeconds(120))) throw failure;
            var b = old.board();
            return new IndexBoard(symbol, b.total(), b.up(), b.flat(), b.down(), b.snapshotTime(), true,
                    b.active(), b.gainers(), b.losers());
        }
    }

    private List<String> members(ListKey key) {
        var codes = new TreeSet<String>();
        for (var stock : client.constituents(key.code())) {
            if (stock == null || stock.thscode() == null || !stock.thscode().matches("[0-9]{6}\\.(SH|SZ|BJ)")
                    || index(stock.thscode())) throw FuyaoFailure.unavailable();
            codes.add(stock.thscode());
        }
        if (codes.isEmpty() || codes.size() > 1000) throw FuyaoFailure.unavailable();
        return List.copyOf(codes);
    }

    private IndexBoard load(String symbol) {
        var all = members.get(new ListKey(symbol, LocalDate.now(clock)), this::members);
        var names = reference.stockDirectory();
        var codes = all.stream().filter(names::containsKey).toList();
        var rows = new HashMap<String, Constituent>();
        long latest = 0;
        for (int i = 0; i < codes.size(); i += BATCH) {
            var batch = codes.subList(i, Math.min(i + BATCH, codes.size()));
            var page = client.snapshot(false, batch);
            if (page.timestamp() == null || page.timestamp() <= 0) continue;
            latest = Math.max(latest, page.timestamp());
            for (var p : page.item()) {
                if (p.thscode() == null || !batch.contains(p.thscode()) || p.last_price() == null
                        || p.last_price().signum() <= 0 || p.price_change_ratio_pct() == null) continue;
                rows.put(p.thscode(), new Constituent(p.thscode(), names.get(p.thscode()), p.last_price(),
                        p.price_change_ratio_pct(), p.turnover(), page.timestamp()));
            }
        }
        if (latest == 0) throw FuyaoFailure.unavailable();
        // 休市也可展示最近快照，必须明确日期。跨日的旧批次不进入本期统计。
        long start = Instant.ofEpochMilli(latest).atZone(SHANGHAI).toLocalDate()
                .atStartOfDay(SHANGHAI).toInstant().toEpochMilli();
        var valid = rows.values().stream().filter(r -> r.snapshotTime() >= start).toList();
        var up = valid.stream().filter(r -> r.changePct().signum() > 0).toList();
        var down = valid.stream().filter(r -> r.changePct().signum() < 0).toList();
        var active = valid.stream().filter(r -> r.turnover() != null && r.turnover().signum() > 0).toList();
        var change = Comparator.comparing(Constituent::changePct);
        return new IndexBoard(symbol, all.size(), up.size(), valid.size() - up.size() - down.size(),
                down.size(), latest, false, top(active, Comparator.comparing(Constituent::turnover).reversed()),
                top(up, change.reversed()), top(down, change));
    }

    private static List<Constituent> top(List<Constituent> rows, Comparator<Constituent> order) {
        return rows.stream().sorted(order.thenComparing(Constituent::thscode)).limit(10).toList();
    }
}
