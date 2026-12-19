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

/**
 * 为行业和概念板块提供排行、热力图及单个板块的行情详情。
 *
 * <p>从 {@link MarketReference} 获取分类目录，按代码分批拉取指数快照。
 * 同一分类的三个入口共享整榜，切换排序或翻页只需在内存中处理。
 * 只有排行页需要向 {@link MarketHistory} 补查当前页的历史走势。
 *
 * <p>整榜可以缺少部分板块，但不能混用最新点位与昨收点位。
 * 当所有板块都缺少最新点位时，允许展示昨收，并暂停按当日指标排名。
 */
final class MarketSectors {
    /** 单次快照请求携带的最大代码数，与页面大小及历史行情批量上限相互独立。 */
    private static final int BATCH = 200;
    private final FuyaoClient client;
    private final Clock clock;
    private final MarketHistory history;
    private final MarketReference reference;
    /** 由行情服务根据交易时段判断快照是否仍可直接复用。 */
    private final Predicate<Instant> fresh;

    /** timestamp 来自所在批次的上游响应，同一整榜内各批次的数据时间可能不同。 */
    private record Row(String name, Price price, Long timestamp) {}

    /**
     * 一次加载得到的分类快照，尚未排序或分页。
     *
     * @param rows 本次按统一点位口径可展示的板块
     * @param missing 目录总数减去可展示数，包括已有最新报价时被排除的仅含昨收的板块
     * @param fetchedAt 本地开始拉取首批数据的时间，缓存年龄包含分批请求耗时
     * @param previousCloseOnly 为真时所有可展示行均只有昨收
     */
    private record Board(List<Row> rows, int missing, Instant fetchedAt, boolean previousCloseOnly) {}

    /** stale 只标记本次请求是否因故障回退，与整榜是否仅含昨收相互独立。 */
    private record Snapshot(Board board, boolean stale) {}

    // 行业、概念各占一个缓存项。五分钟是写入后的保留上限，期间仍由 fresh 决定是否刷新。
    private final Cache<String, Board> boards = Caffeine.newBuilder()
            .maximumSize(2).expireAfterWrite(Duration.ofMinutes(5)).build();

    MarketSectors(FuyaoClient client, Clock clock, MarketHistory history, MarketReference reference, Predicate<Instant> fresh) {
        this.client = client;
        this.clock = clock;
        this.history = history;
        this.reference = reference;
        this.fresh = fresh;
    }

    /**
     * 按分类原子刷新整榜，并发请求可复用刚完成的刷新结果。
     * 刷新失败时，仅对允许回退的异常使用抓取时间距今不足两分钟的旧榜。
     * 回退不会重新写入缓存，连续失败也不会延长可回退时间。
     *
     * @param tag 行业 {@code industry} 或概念 {@code cn_concept}
     * @throws FuyaoFailure 刷新失败且无法回退时抛出
     */
    private Snapshot snapshot(String tag) {
        if (!("industry".equals(tag) || "cn_concept".equals(tag))) throw invalid();
        Board board;
        boolean stale = false;
        try {
            board = boards.asMap().compute(tag, (key, old) ->
                    old != null && fresh.test(old.fetchedAt()) ? old : load(key));
        } catch (FuyaoFailure failure) {
            // compute 的映射函数抛出异常时，原有映射保持不变。
            board = boards.getIfPresent(tag);
            if (!failure.canUseStale() || board == null
                    || !board.fetchedAt().isAfter(clock.instant().minusSeconds(120))) throw failure;
            stale = true;
        }
        return new Snapshot(board, stale);
    }

    /** 按代码返回分类下全部可展示的板块，由前端按成交额筛选并分配热力图面积。 */
    SectorMap heatmap(String tag) {
        var snapshot = snapshot(tag);
        var board = snapshot.board();
        // 不为数百个板块逐一查历史，列表与热力图读取同一份整榜快照。
        var items = board.rows().stream().sorted(Comparator.comparing(r -> r.price().thscode()))
                .map(row -> sector(row, List.of())).toList();
        return new SectorMap(tag, items.size(), board.missing(), snapshot.stale(), board.previousCloseOnly(), items);
    }

    /**
     * 先校验代码所属分类，再从整榜按代码定位。榜单排名变化不会改变查询目标。
     *
     * @param tag 用于校验板块归属的行业或概念分类
     * @param code 六位数字加 {@code .TI} 后缀的板块指数代码
     * @throws FuyaoFailure 获取整榜失败，或代码在目录中但当前榜单没有对应报价
     */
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

    /**
     * 对全部可展示板块排序后截取指定页。仅有昨收时按代码升序展示。
     *
     * @param tag 参与本次排名的行业或概念分类
     * @param sort 排名依据，涨跌幅 {@code changePct} 或成交额 {@code turnover}
     * @param order 数值升序 {@code asc} 或降序 {@code desc}
     * @param page 从 1 开始的页码，超出末页时返回空列表并保留总数
     * @param size 每页 1 至 10 条，保证一页走势可通过一次批量历史查询获取
     */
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

    /** 统一列表与热力图的字段口径。缺少最新点位时只保留昨收和已有历史走势。 */
    private Sector sector(Row row, List<Close> closes) {
        Price p = row.price();
        boolean hasPrice = p.last_price() != null;
        return new Sector(p.thscode(), row.name(), p.last_price(), p.prev_price(),
                hasPrice ? p.price_change_ratio_pct() : null, hasPrice ? p.volume() : null,
                hasPrice ? p.turnover() : null, row.timestamp(), closes);
    }

    /**
     * 逐批收集目录内的报价。某批成功但缺少个别代码时计入缺失数，
     * 任一批请求抛出异常时则放弃本轮结果，由 {@link #snapshot(String)} 决定是否回退整榜。
     */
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

    /** 查询当前页最近最多 20 个已收盘交易日的走势。历史服务异常时仍保留排行和报价。 */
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
