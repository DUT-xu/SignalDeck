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

    @Test void concurrentQueriesShareOneLoad() throws Exception {
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> tasks = Collections.nCopies(30, () -> service.quotes(INDEX).items().size());
            for (var future : pool.invokeAll(tasks)) assertEquals(1, future.get());
            assertEquals(1, client.snapshots.get());
        } finally { pool.shutdownNow(); }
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
        assertEquals(3,overview.items().size());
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
