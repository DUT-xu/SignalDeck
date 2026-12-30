package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoData.Price;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.*;
import com.hui.signaldeck.service.MarketService;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

import static com.hui.signaldeck.service.impl.MarketReference.*;

/** 按个股和指数分别批量查询，再按调用方的代码顺序合并结果。共享缓存只保存行情数据。 */
@Service
public class MarketServiceImpl implements MarketService {
    MarketReference reference() { return reference; }
    MarketHistory history() { return history; }

    private final FuyaoClient client;
    private final MarketReference reference;
    private final MarketHistory history;
    private final MarketSectors sectors;
    private final IndexConstituents constituents;
    private final MarketNews news;
    private final Clock clock;
    private final Duration activeTtl;
    private final Object stocksLock = new Object();
    private final Object indicesLock = new Object();
    // timestamp 供用户判断行情时点，fetchedAt 仅用于计算本地缓存年龄。
    private record Snapshot(Price price, Long timestamp, Instant fetchedAt) {}
    private final Cache<String, Snapshot> snapshots = Caffeine.newBuilder().maximumSize(10000)
            .expireAfterWrite(Duration.ofMinutes(5)).build();
    // 估值独立加载，权限不足或某一指标缺失时，行情快照和 K 线仍可用。
    private final Cache<String, Valuation> valuations = Caffeine.newBuilder().maximumSize(10000)
            .expireAfterWrite(Duration.ofMinutes(5)).build();

    @Autowired
    public MarketServiceImpl(FuyaoClient client, @Value("${fuyao.snapshot-ttl-seconds:15}") int ttl) {
        this(client, Clock.system(SHANGHAI), Duration.ofSeconds(Math.max(1, Math.min(120, ttl))));
    }

    MarketServiceImpl(FuyaoClient client, Clock clock, Duration activeTtl) {
        this.client = client;
        this.clock = clock;
        this.activeTtl = activeTtl;
        reference = new MarketReference(client, clock);
        history = new MarketHistory(client, clock, reference);
        sectors = new MarketSectors(client, clock, history, reference, this::fresh);
        constituents = new IndexConstituents(client, clock, reference, this::fresh);
        news = new MarketNews(client, clock);
    }

    @Override
    public NewsPage news(String channel, String cursor, String since, String date, String code) {
        return news.list(channel, cursor, since, date, code);
    }

    @Override
    public NewsDetail newsDetail(String kind, String id) {
        return news.detail(kind, id);
    }

    @Override
    public byte[] newsCover(String file, boolean featured) {
        return news.images.get(file, featured);
    }

    @PreDestroy
    void close() {
        reference.close();
    }

    @Override
    public List<Instrument> search(String q, int limit) {
        return reference.search(q, limit);
    }

    @Override
    public boolean supportsWatchlist(List<String> codes) {
        return reference.supportsWatchlist(codes);
    }

    @Override
    public History bars(String code, String interval, String from, String to, String adjust) {
        return history.bars(code, interval, from, to, adjust);
    }

    @Override
    public boolean isTradingDay() {
        LocalDate today = LocalDate.now(clock);
        if (today.getDayOfWeek().getValue() > 5) return false;
        // 日历不可用时不能让浏览器把猜测的交易状态缓存一整天。
        return reference.calendar().orElseThrow(FuyaoFailure::unavailable).contains(today);
    }

    @Override
    public Quotes overview() {
        return fetch(INDICES, true);
    }

    @Override
    public IndexBoard constituents(String code) {
        return constituents.board(code);
    }

    @Override
    public SectorPage sectors(String tag, String sort, String order, int page, int size) {
        return sectors.rank(tag, sort, order, page, size);
    }

    @Override
    public SectorMap sectorMap(String tag) {
        return sectors.heatmap(tag);
    }

    @Override
    public Quote sectorDetail(String tag, String code) {
        return sectors.detail(tag, code);
    }

    @Override
    public Valuation valuation(String raw) {
        String symbol = code(raw);
        if (index(symbol)) throw invalid();
        return valuations.get(symbol, key -> {
            var page = client.valuation(key);
            return page.item().stream().filter(row -> key.equals(row.thscode())).findFirst()
                    .map(row -> new Valuation(key, row.pe_ttm(), row.pb_mrq(), page.timestamp()))
                    .orElseGet(() -> new Valuation(key, null, null, null));
        });
    }

    @Override
    public Quotes quotes(String codes) {
        return fetch(batchCodes(codes), false);
    }

    @Override
    public Map<String, List<String>> industries(String codes) {
        var stocks = batchCodes(codes);
        if (stocks.stream().anyMatch(MarketReference::index)) throw invalid();
        return reference.industries(stocks);
    }

    private static List<String> batchCodes(String codes) {
        if (codes == null || codes.length() > 300) throw invalid();
        // 保留末尾空项，使多余逗号也能触发校验。数量上限按去重前的输入计算。
        String[] input = codes.split(",", -1);
        if (input.length > 20) throw invalid();
        return Arrays.stream(input).map(MarketReference::code).distinct().toList();
    }

    /** 个股和指数分接口请求，再按输入顺序组装，避免缓存命中顺序或上游返回顺序改变自选列表。 */
    private Quotes fetch(List<String> codes, boolean overview) {
        Map<String, Snapshot> available = new HashMap<>();
        Set<String> stale = new HashSet<>();
        FuyaoFailure failure = null;
        for (boolean index : new boolean[]{true, false}) {
            List<String> group = codes.stream().filter(s -> index(s) == index).toList();
            if (group.isEmpty()) continue;
            try {
                load(index, group, available, stale);
            } catch (FuyaoFailure e) {
                if (failure == null || e.canUseStale()) failure = e;
            }
        }
        // 只要有一组或部分缓存可用，就保留这些报价，其余代码放入 unavailableCodes。
        if (available.isEmpty() && failure != null) throw failure;
        Map<String, List<Close>> lines = Map.of();
        if (overview && !available.isEmpty()) {
            try {
                lines = history.sparklines(INDICES, 30);
            } catch (FuyaoFailure ignored) {
                // 历史收盘价只用于概览小图，获取失败仍可展示指数快照。
            }
        }
        var quotes = new ArrayList<Quote>();
        var missing = new ArrayList<String>();
        for (String symbol : codes) {
            Snapshot cached = available.get(symbol);
            if (cached == null) {
                missing.add(symbol);
                continue;
            }
            var p = cached.price();
            quotes.add(new Quote(symbol, reference.name(symbol), index(symbol) ? "a-share-index" : "a-share",
                    p.last_price(), p.price_change(), p.price_change_ratio_pct(), p.prev_price(),
                    p.open_price(), p.high_price(), p.low_price(), p.volume(), p.turnover(),
                    cached.timestamp(), stale.contains(symbol), lines.getOrDefault(symbol, List.of())));
        }
        return new Quotes(quotes, missing);
    }

    /**
     * 按上海时间判断是否可复用快照。交易中使用短缓存，休市时最长复用 5 分钟。
     * 开盘边界优先于短缓存期限，避免刚开盘仍显示休市时取到的价格。
     */
    private boolean fresh(Instant fetchedAt) {
        var now = ZonedDateTime.now(clock);
        var then = fetchedAt.atZone(SHANGHAI);
        // 分别在早盘集合竞价开始和午后开盘时刷新。
        if (!now.toLocalDate().equals(then.toLocalDate())) return false;
        for (LocalTime opening : List.of(LocalTime.of(9,15), LocalTime.of(13,0))) {
            if (then.toLocalTime().isBefore(opening) && !now.toLocalTime().isBefore(opening)) return false;
        }
        Duration age = Duration.between(fetchedAt, now.toInstant());
        if (age.compareTo(activeTtl) < 0) return true;
        if (age.compareTo(Duration.ofMinutes(5)) >= 0) return false;
        int time = now.getHour() * 100 + now.getMinute();
        boolean inSession = time >= 915 && time <= 1130 || time >= 1300 && time <= 1500;
        if (!inSession) {
            int previous = then.getHour() * 100 + then.getMinute();
            if (previous <= 1130 && time > 1130 || previous <= 1500 && time > 1500) return false;
            return true;
        }
        return !reference.trading(now.toLocalDate());
    }

    /**
     * 个股和指数各用一把锁。进入锁后再查缓存，使重叠自选列表只补查仍缺失的代码。
     * 回退时保留旧快照的抓取时间，连续失败不会延长两分钟的回退期限。
     */
    private void load(boolean index, List<String> codes, Map<String, Snapshot> result, Set<String> stale) {
        synchronized (index ? indicesLock : stocksLock) {
            var missing = new ArrayList<String>();
            for (var code : codes) {
                Snapshot cached = snapshots.getIfPresent(code);
                if (cached != null && fresh(cached.fetchedAt())) result.put(code, cached);
                else missing.add(code);
            }
            if (missing.isEmpty()) return;
            try {
                var page = client.snapshot(index, missing);
                // 正常响应中缺少最新价的标的保持缺失。只有允许回退的异常才会使用旧快照。
                for (Price price : page.item()) {
                    if (price.thscode() == null || !missing.contains(price.thscode()) || price.last_price() == null) continue;
                    var snapshot = new Snapshot(price, page.timestamp(), clock.instant());
                    snapshots.put(price.thscode(), snapshot);
                    result.put(price.thscode(), snapshot);
                }
            } catch (FuyaoFailure ex) {
                if (ex.canUseStale()) {
                    for (String code : missing) {
                        Snapshot cached = snapshots.getIfPresent(code);
                        if (cached != null && cached.fetchedAt().isAfter(clock.instant().minusSeconds(120))) {
                            result.put(code, cached);
                            stale.add(code);
                        }
                    }
                }
                throw ex;
            }
        }
    }
}
