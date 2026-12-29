package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.hui.signaldeck.service.impl.MarketReference.*;
import static org.junit.jupiter.api.Assertions.*;

class MarketServiceTest {
    private static final String INDEX = "000001.SH";
    private static final String STOCK = "000001.SZ";
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal TEN = BigDecimal.TEN;

    // 用可控时钟推进交易时段和快照年龄，测试无需实际等待午休或缓存过期。
    static class MutableClock extends Clock {
        Instant current = Instant.parse("2026-12-17T02:00:00Z");
        @Override public ZoneId getZone() { return SHANGHAI; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(current,zone); }
        @Override public Instant instant() { return current; }
    }
    private final MutableClock clock = new MutableClock();

    private static long ms(String iso) {
        return LocalDate.parse(iso).atStartOfDay(SHANGHAI).toInstant().toEpochMilli();
    }

    private static Candle candle(String day, BigDecimal open, BigDecimal close, BigDecimal volume) {
        return new Candle(ms(day),open,open.max(close),open.min(close),close,volume,TEN);
    }

    static class Stub extends FuyaoClient {
        Stub() { super(false, ""); }
        final AtomicInteger snapshots = new AtomicInteger();
        final AtomicInteger histories = new AtomicInteger();
        List<Group> groups = List.of();
        boolean failed;
        boolean failHistory;
        String period;
        String adjust;
        long start;
        List<String> days = List.of("20251229","20251230","20251231","20260102","20261217");
        @Override public List<TradingDay> calendar(LocalDate start, LocalDate end) {
            return days.stream().map(TradingDay::new).toList();
        }
        @Override public Page<Price> snapshot(boolean index, List<String> codes) {
            snapshots.incrementAndGet();
            if (failed) throw new FuyaoFailure(5002);
            return new Page<>(123L, codes.stream().map(c ->
                    new Price(c,TEN,TWO,ONE,ONE,ONE,TEN,ONE,null,null)).toList());
        }
        @Override public List<Group> history(boolean index, List<String> codes, String interval,
                                             long start, long end, String adjust) {
            histories.incrementAndGet();
            if (failHistory) throw new FuyaoFailure(5003);
            this.adjust = adjust;
            this.period = interval;
            this.start = start;
            return groups;
        }
    }
    private final Stub client = new Stub();
    private final MarketServiceImpl service = new MarketServiceImpl(client, clock, Duration.ofSeconds(15));

    @AfterEach void cleanup() { service.close(); }

    @Test void tradingDayUsesShanghaiDateAndDoesNotLoadQuotes() {
        assertTrue(service.isTradingDay());
        clock.current = Instant.parse("2026-12-17T16:00:00Z");
        assertFalse(service.isTradingDay()); // 周五未列入模拟交易日历
        clock.current = Instant.parse("2026-12-19T02:00:00Z");
        client.days = List.of("20261219");
        assertFalse(service.isTradingDay());
        clock.current = Instant.parse("2026-12-21T02:00:00Z");
        client.days = List.of();
        assertThrows(FuyaoFailure.class, service::isTradingDay);
        assertEquals(0, client.snapshots.get());
        assertEquals(0, client.histories.get());
    }

    @Test void sectorsRankAllBatchesBeforePagingAndLoadOnlyVisibleTrends() {
        var upstream = new Stub() {
            int catalogs;
            List<String> requested;
            @Override public List<Security> sectorCatalog(String tag) {
                catalogs++;
                var list = new ArrayList<Security>();
                for (int i = 0; i < 204; i++) list.add(new Security((881000 + i) + ".TI", "行业" + i, null));
                list.add(new Security("881201.ti", "重复", null));
                list.add(new Security(STOCK, "个股", null));
                return list;
            }
            @Override public Page<Price> snapshot(boolean index, List<String> codes) {
                assertTrue(index);
                snapshots.incrementAndGet();
                return new Page<>(123L, codes.stream().filter(c -> !c.equals("881203.TI")).map(c -> {
                    int n = Integer.parseInt(c.substring(3, 6));
                    return new Price(c,TEN,ONE,n == 202 ? null : BigDecimal.valueOf(n / 2),
                            ONE,ONE,TEN,ONE,ONE,BigDecimal.valueOf(202 - n));
                }).toList());
            }
            @Override public List<Group> history(boolean index, List<String> codes, String interval,
                                                 long start, long end, String adjust) {
                assertTrue(index);
                assertNull(adjust);
                assertEquals("1d", interval);
                requested = codes;
                return super.history(index, codes, interval, start, end, adjust);
            }
        };
        var market = new MarketServiceImpl(upstream, clock, Duration.ofSeconds(15));
        try {
            var first = market.sectors("industry", "changePct", "desc", 1, 2);
            assertEquals(203, first.total());
            var map = market.sectorMap("industry");
            assertEquals(203, map.items().size());
            assertEquals(1, map.unavailableCount());
            assertTrue(map.items().stream().allMatch(s -> s.recentCloses().isEmpty()));
            assertEquals("行业200", market.sectorDetail("industry", "881200.ti").name());
            assertEquals(1, upstream.histories.get());
            assertEquals(1, first.unavailableCount());
            assertEquals("行业200", first.items().get(0).name());
            assertEquals(List.of("881200.TI", "881201.TI"), upstream.requested);
            assertEquals("881198.TI", market.sectors("industry","changePct","desc",2,2).items().get(0).thscode());
            assertEquals("881202.TI", market.sectors("industry","turnover","asc",1,2).items().get(0).thscode());
            assertNull(market.sectors("industry","changePct","asc",21,10).items().get(2).changePct());
            int queries = upstream.histories.get();
            assertTrue(market.sectors("industry","turnover","desc",22,10).items().isEmpty());
            assertEquals(queries, upstream.histories.get());
            assertEquals(1, upstream.catalogs);
            assertEquals(2, upstream.snapshots.get());
        } finally { market.close(); }
    }

    @Test void sectorsShowPreviousCloseOnlyUntilOpeningAndNeverMixPrices() {
        var upstream = new Stub() {
            @Override public List<Security> sectorCatalog(String tag) {
                return List.of(new Security("881002.TI", "乙", null), new Security("881001.TI", "甲", null));
            }
            @Override public Page<Price> snapshot(boolean index, List<String> codes) {
                boolean open = snapshots.incrementAndGet() > 1;
                return new Page<>(123L, List.of(
                        new Price("881002.TI", open ? TEN : null, ONE, ONE, TWO, null,null,null,TEN,TEN),
                        new Price("881001.TI", null,null,null, ONE, null,null,null,null,null)));
            }
        };
        var market = new MarketServiceImpl(upstream, clock, Duration.ofSeconds(15));
        try {
            clock.current = Instant.parse("2026-12-17T01:14:59Z");
            var before = market.sectors("industry","changePct","desc",1,6);
            assertTrue(before.previousCloseOnly());
            assertTrue(market.sectorMap("industry").previousCloseOnly());
            var detail = market.sectorDetail("industry", "881002.TI");
            assertEquals(TWO, detail.prevPrice());
            assertNull(detail.lastPrice());
            assertNull(detail.turnover());
            assertEquals(2, before.total());
            assertEquals("甲", before.items().get(0).name());
            var row = before.items().get(1);
            assertEquals(TWO, row.previousClose());
            assertNull(row.lastPrice());
            assertNull(row.changePct());
            assertNull(row.turnover());
            assertNull(row.volume());
            clock.current = clock.current.plusSeconds(2);
            var after = market.sectors("industry","changePct","desc",1,6);
            assertFalse(after.previousCloseOnly());
            assertEquals(1, after.total());
            assertEquals(1, after.unavailableCount());
            assertEquals(TEN, after.items().get(0).lastPrice());
        } finally { market.close(); }
    }

    @Test void sectorBarsUseOnlyCatalogIndicesAndAggregateDailyCandles() {
        String symbol = "886042.TI";
        var upstream = new Stub() {
            @Override public List<Security> sectorCatalog(String tag) {
                return List.of(new Security(tag.equals("industry") ? "881101.TI" : symbol, tag, null));
            }
            @Override public List<Group> history(boolean index, List<String> codes, String interval,
                                                 long start, long end, String adjust) {
                assertTrue(index);
                assertEquals(List.of(symbol), codes);
                assertNull(adjust);
                assertEquals("1d", interval);
                return List.of(new Group(symbol, 123L, List.of(candle("2026-12-15", ONE, TWO, ONE),
                        candle("2026-12-16", TWO, TEN, TWO))));
            }
        };
        var market = new MarketServiceImpl(upstream, clock, Duration.ofSeconds(15));
        try {
            String from = "2026-12-15", to = "2026-12-17";
            assertEquals(2, market.bars("886042.ti","1d",from,to,null).bars().size());
            for (var interval : List.of("1w","1mo")) {
                var bars = market.bars(symbol, interval, from, to, null).bars();
                assertEquals(1, bars.size());
                assertEquals(ONE, bars.get(0).open());
                assertEquals(TEN, bars.get(0).close());
                assertEquals(ONE.add(TWO), bars.get(0).volume());
                assertTrue(bars.get(0).partial());
            }
            assertThrows(BusinessException.class, () -> market.bars("999999.TI","1d",from,to,null));
            assertThrows(BusinessException.class, () -> market.bars(symbol,"1d",from,to,"none"));
            assertThrows(BusinessException.class, () -> market.sectorMap("region"));
            assertThrows(BusinessException.class, () -> market.sectorDetail("industry", symbol));
        } finally { market.close(); }
    }

    @Test void sectorHistoryFailureAndSnapshotFallbackKeepOriginalTimes() {
        var upstream = new Stub() {
            @Override public List<Security> sectorCatalog(String tag) {
                return List.of(new Security(tag.equals("industry") ? "881101.TI" : "886042.TI", tag, null));
            }
        };
        var market = new MarketServiceImpl(upstream, clock, Duration.ofSeconds(15));
        try {
            upstream.groups = List.of(new Group("881101.TI", 123L, List.of(
                    candle("2026-12-16", ONE, TWO, TEN), candle("2026-12-17", TWO, TEN, TEN))));
            var industry = market.sectors("industry","changePct","desc",1,10);
            assertEquals(1, industry.items().get(0).recentCloses().size());
            upstream.failHistory = true;
            var concept = market.sectors("cn_concept","changePct","desc",1,10);
            assertEquals("886042.TI", concept.items().get(0).thscode());
            assertTrue(concept.items().get(0).recentCloses().isEmpty());
            clock.current = clock.current.plusSeconds(16);
            upstream.failed = true;
            var old = market.sectors("cn_concept","changePct","desc",1,10);
            assertTrue(old.stale());
            assertEquals(123L, old.items().get(0).snapshotTime());
            clock.current = clock.current.plusSeconds(105);
            assertThrows(FuyaoFailure.class, () -> market.sectors("cn_concept","changePct","desc",1,10));
            assertThrows(BusinessException.class, () -> market.quotes("881101.TI"));
        } finally { market.close(); }
    }

    @Test void concurrentQueriesShareOneLoad() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> tasks = Collections.nCopies(30, () -> service.quotes(INDEX).items().size());
            for (var future : pool.invokeAll(tasks)) assertEquals(1, future.get());
            assertEquals(1, client.snapshots.get());
        } finally { pool.shutdownNow(); }
    }

    @Test void cachedNewsSurvivesUnavailableUpstreamWithoutCachingFailures() {
        var calls = new AtomicInteger();
        var news = new MarketNews(new Stub() {
            @Override public tools.jackson.databind.JsonNode news(NewsEndpoint endpoint, Map<String, ?> params) {
                if (calls.incrementAndGet() > 1) throw FuyaoFailure.unavailable();
                return tools.jackson.databind.json.JsonMapper.builder().build().readTree("{\"items\":[]}");
            }
        },clock);
        var cached = news.list("flash","","","","");
        assertThrows(FuyaoFailure.class, () -> news.list("flash","123","","",""));
        assertSame(cached,news.list("flash","","","",""));
        assertThrows(FuyaoFailure.class, () -> news.list("flash","123","","",""));
        assertEquals(3,calls.get());
    }

    @Test void staleSnapshotExpiresAndKeepsSourceTime() {
        assertFalse(service.quotes(INDEX).items().get(0).stale());
        client.failed = true;
        clock.current = clock.current.plusSeconds(14);
        assertFalse(service.quotes(INDEX).items().get(0).stale());
        clock.current = clock.current.plusSeconds(2);
        var quote = service.quotes(INDEX).items().get(0);
        assertTrue(quote.stale());
        assertEquals(123L,quote.snapshotTime());
        clock.current = clock.current.plusSeconds(105);
        assertThrows(FuyaoFailure.class, () -> service.quotes(INDEX));
    }

    @Test void refreshAtReopening() {
        clock.current = Instant.parse("2026-12-17T04:59:40Z");
        service.quotes(INDEX);
        clock.current = clock.current.plusSeconds(17);
        service.quotes(INDEX);
        assertEquals(1, client.snapshots.get());
        clock.current = clock.current.plusSeconds(4);
        service.quotes(INDEX);
        assertEquals(2, client.snapshots.get());
    }

    // 模拟跨年短周、乱序及重复日线，再单独验证缺失成交量不会影响成交额。
    @Test void crossYearShortWeekAndNullVolume() {
        client.groups = List.of(new Group(INDEX, null, List.of(
                candle("2026-01-02", TEN, TWO, ONE),
                candle("2025-12-29", TWO, ONE, TEN),
                candle("2025-12-30", ONE, TWO, ONE),
                candle("2025-12-31", TWO, TEN, ONE),
                candle("2025-12-31", TWO, TEN, ONE))));
        var bars = service.bars(INDEX,"1w","2025-12-31","2026-01-02",null).bars();
        assertEquals("1d", client.period);
        assertNull(client.adjust);
        assertEquals(ms("2025-12-29"),client.start);
        assertEquals(1,bars.size());
        var bar = bars.get(0);
        assertEquals(ms("2026-01-02"),bar.dateMs());
        assertEquals(TWO,bar.open());
        assertEquals(TWO,bar.close());
        assertEquals(TEN,bar.high());
        assertEquals(ONE,bar.low());
        assertEquals(BigDecimal.valueOf(13),bar.volume());
        assertEquals(BigDecimal.valueOf(40),bar.turnover());
        assertFalse(bar.partial());

        client.groups = List.of(new Group(INDEX,null,List.of(
                candle("2025-12-29",ONE,TEN,null),candle("2025-12-31",TEN,TWO,TEN))));
        var month = service.bars(INDEX,"1mo","2025-12-01","2025-12-31",null).bars().get(0);
        assertTrue(month.partial());
        assertNull(month.volume());
    }

    @Test void overviewUsesLastThirtyCompletedClosesForEachIndex() {
        var rows = new ArrayList<Candle>();
        LocalDate today = LocalDate.now(clock);
        for (int i = 0; rows.size() < 36; i++) {
            LocalDate day = today.minusDays(i);
            if (day.getDayOfWeek().getValue() <= 5)
                rows.add(candle(day.toString(), ONE, BigDecimal.valueOf(rows.size() + 1), ONE));
        }
        client.groups = INDICES.stream().map(code -> new Group(code, null, rows)).toList();
        var result = service.overview();
        assertEquals(10, result.items().size());
        assertEquals("北证50", result.items().get(3).name());
        assertEquals("a-share-index", result.items().get(3).assetType());
        assertEquals(1, client.snapshots.get());
        assertThrows(BusinessException.class, () -> service.industries("899050.BJ"));
        assertThrows(BusinessException.class, () -> service.bars("899050.BJ","1d","2026-12-01","2026-12-17","forward"));
        assertFalse(service.bars("899050.BJ","1d","2026-12-01","2026-12-17",null).bars().isEmpty());
        for (var quote : result.items()) {
            var closes = quote.recentCloses();
            assertEquals(30, closes.size());
            // 输入为倒序，今天尚未收盘，最晚一条应是昨天。
            assertEquals(BigDecimal.valueOf(31), closes.get(0).close());
            assertEquals(TWO, closes.get(29).close());
        }
        assertEquals(1, client.histories.get());
    }

    @Test void currentDayExcludedFromOverviewButPresentInBars() {
        client.groups = List.of(new Group(INDEX, null, List.of(
                candle("2026-12-16",ONE,TWO,ONE),candle("2026-12-17",TWO,TEN,ONE))));
        var overview = service.overview();
        assertEquals(1,overview.items().get(0).recentCloses().size());
        var bars = service.bars(INDEX,"1d","2026-12-16","2026-12-17",null).bars();
        assertEquals(2,bars.size());
        assertTrue(bars.get(1).partial());
        assertEquals(1,client.histories.get());
    }

    @Test void missingSparklineDoesNotBreakOverview() {
        client.failHistory = true;
        var overview = service.overview();
        assertEquals(10,overview.items().size());
        assertTrue(overview.items().get(0).recentCloses().isEmpty());
    }

    @Test void distinguishMissingAndEmptyAndSeparateAdjustments() {
        client.groups = List.of(new Group(STOCK,null,List.of()));
        assertTrue(service.bars(STOCK,"1mo","2025-01-01","2025-06-01",null).bars().isEmpty());
        assertEquals("1mo",client.period);
        assertEquals("forward",client.adjust);
        service.bars(STOCK,"1mo","2025-01-01","2025-06-01","none");
        assertEquals("none",client.adjust);
        assertEquals(2,client.histories.get());
        var e = assertThrows(FuyaoFailure.class, () ->
                service.bars("600519.SH","1mo","2025-01-01","2025-06-01",null));
        assertEquals(40400,e.getCode());
    }

    @Test void rejectBadInputsBeforeCallingUpstream() {
        assertThrows(BusinessException.class, () -> service.bars(INDEX,"1d","2021-12-16","2026-12-17",null));
        assertThrows(BusinessException.class, () -> service.bars(STOCK,"1d","2015-12-15","2026-12-17",null));
        assertThrows(BusinessException.class, () -> service.bars(STOCK,"1m","2026-12-15","2026-12-17",null));
        assertThrows(BusinessException.class, () -> service.bars(STOCK,"1d","2026-12-17","2026-12-16",null));
        assertThrows(BusinessException.class, () -> service.bars(STOCK,"1d","2026-12-15","2026-12-18",null));
        assertThrows(BusinessException.class, () -> service.bars(STOCK,"1d","bad","2026-12-17",null));
        assertThrows(BusinessException.class, () -> service.search(" ",5));
        assertThrows(BusinessException.class, () -> service.search("平安",21));
        assertEquals(0,client.histories.get());
    }
}
