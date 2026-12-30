package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.Constituent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.stream.IntStream;

import static java.math.BigDecimal.*;
import static org.junit.jupiter.api.Assertions.*;

class IndexConstituentsTest {
    private final MarketServiceTest.MutableClock clock = new MarketServiceTest.MutableClock();
    private static final String INDEX = "000852.SH";
    private final long time = clock.millis();

    private static Price price(String code, BigDecimal pct, BigDecimal turnover) {
        return new Price(code, TEN, null, pct, null, null, null, null, null, turnover);
    }

    private class Client extends MarketServiceTest.Stub {
        int calls, failure;
        boolean previous;
        List<Security> stocks = IntStream.rangeClosed(1, 201)
                .mapToObj(i -> new Security("%06d.SZ".formatted(i), "股票" + i, "a-share")).toList();

        @Override public List<Security> directory(int offset, int limit) { return stocks; }
        @Override public List<Security> constituents(String code) {
            calls++;
            var list = new ArrayList<>(stocks);
            list.add(stocks.get(0));
            list.add(new Security("600036.SH", "不在目录", null));
            return list;
        }
        @Override public Page<Price> snapshot(boolean index, List<String> codes) {
            assertFalse(index);
            assertTrue(codes.size() <= 200);
            snapshots.incrementAndGet();
            if (failure != 0) throw new FuyaoFailure(failure);
            if (codes.size() == 1) return new Page<>(previous ? time - 86400000 : time, List.of(
                    price("000201.SZ", TEN, TEN), price("000001.SZ", TEN, TEN)));
            var items = new ArrayList<>(List.of(
                    price("000001.SZ", ONE, ONE), price("000002.SZ", ONE.negate(), ONE),
                    price("000003.SZ", ZERO, null), price("000004.SZ", null, TEN),
                    price("600036.SH", TEN, TEN)));
            for (int i = 10; i < 25; i++) items.add(price("0000" + i + ".SZ", ONE, ONE));
            return new Page<>(time, items);
        }
    }
    private final Client client = new Client();
    private final MarketServiceImpl service = new MarketServiceImpl(client, clock, Duration.ofSeconds(15));
    @AfterEach void close() { service.close(); }

    @Test void rankAcrossBatchesAndExcludeMissingAndUnrequested() {
        var result = service.constituents(INDEX);
        assertEquals(202, result.total());
        assertEquals(17, result.up());
        assertEquals(1, result.down());
        assertEquals(1, result.flat());
        assertEquals(10, result.active().size());
        assertEquals(10, result.gainers().size());
        assertEquals(List.of("000201.SZ", "000001.SZ", "000002.SZ"),
                result.active().stream().limit(3).map(Constituent::thscode).toList());
        assertEquals("000002.SZ", result.losers().get(0).thscode());
        assertEquals(result, service.constituents(INDEX));
        assertEquals(2, client.snapshots.get());
        assertEquals(1, client.calls);
    }

    @Test void whitelistAndDay() {
        for (String code : List.of("000001.SH", "600036.SH", "399673.SH", "000300", "000300.SH,000016.SH"))
            assertThrows(BusinessException.class, () -> service.constituents(code));
        assertEquals(0, client.calls);
        client.previous = true;
        for (String code : MarketReference.INDICES.subList(4, 10)) {
            var board = service.constituents(code);
            assertEquals(code, board.code());
            assertEquals(16, board.up());
            assertEquals(time, board.snapshotTime());
        }
    }

    @Test void fallbackPreservesTimeAndDoesNotExtendLifetime() {
        service.constituents(INDEX);
        clock.current = clock.current.plusSeconds(20);
        client.failure = 5002;
        var old = service.constituents(INDEX);
        assertTrue(old.stale());
        assertEquals(time, old.snapshotTime());
        client.failure = 2001;
        assertThrows(FuyaoFailure.class, () -> service.constituents(INDEX));
        clock.current = clock.current.plusSeconds(100);
        client.failure = 5002;
        assertThrows(FuyaoFailure.class, () -> service.constituents(INDEX));
        assertEquals(1, client.calls);
    }
}
