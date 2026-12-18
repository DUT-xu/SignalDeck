package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoData.Security;
import com.hui.signaldeck.service.MarketService;
import com.hui.signaldeck.service.impl.WatchlistService.Change;
import com.hui.signaldeck.service.impl.WatchlistService.View;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WatchlistServiceTest {
    private WatchlistService service;
    private JdbcTemplate db;
    private MarketService market;

    @BeforeEach void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;MODE=MySQL;NON_KEYWORDS=USER");
        new ResourceDatabasePopulator(new ClassPathResource("market-schema.sql")).execute(ds);
        db = new JdbcTemplate(ds);
        db.update("INSERT INTO `user` (id,userAccount,userPassword) VALUES (1,'one','x'),(2,'two','x')");
        market = mock(MarketService.class);
        when(market.supportsWatchlist(anyList())).thenReturn(true);
        when(market.quotes(anyString())).thenThrow(FuyaoFailure.unavailable());
        service = new WatchlistService(db, new TransactionTemplate(new DataSourceTransactionManager(ds)), market);
    }

    private Change single(View view, String code) {
        return new Change(view.version(), code, null, null, null);
    }

    private Change batch(View view, String... codes) {
        return new Change(view.version(), null, List.of(codes), null, null);
    }

    @Test void importIsOneTimeAndAccountsAreIsolated() {
        var request = batch(service.list(1), "000001.SH", "000001.SZ", "000001.SZ");
        var both = service.change(1,"import",request);
        assertEquals(2, both.items().size());
        assertEquals("a-share-index", both.items().get(0).assetType());
        assertFalse(service.list(2).initialized());
        assertThrows(BusinessException.class, () -> service.change(2,"import",request));
        var a = service.change(1,"remove",single(both,"000001.SH"));
        var empty = service.change(1,"remove",single(a,"000001.SZ"));
        assertTrue(empty.initialized());
        assertEquals(empty, service.change(1,"import",request));
        var back = service.change(1,"add",single(empty,"000001.SZ"));
        assertNull(back.items().get(0).followPrice());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM user_watchlist", Integer.class));
    }

    @Test void editPinSortAndValidate() {
        var view = service.change(1,"import",batch(service.list(1),"000001.SH","000001.SZ"));
        var sorted = service.change(1,"sort",batch(view,"000001.SZ","000001.SH"));
        assertEquals("000001.SZ", sorted.items().get(0).thscode());
        var edited = service.change(1,"edit",new Change(sorted.version(),"000001.SH",null,true,"  指数  "));
        assertEquals("指数", edited.items().get(0).remark());
        assertTrue(edited.items().get(0).pinned());
        assertThrows(BusinessException.class, () -> service.change(1,"sort",batch(edited,"000001.SH","000001.SH")));
        assertThrows(BusinessException.class, () -> service.change(1,"edit",
                new Change(edited.version(),"000001.SH",null,true,"字".repeat(501))));
        when(market.supportsWatchlist(List.of("999999.SZ"))).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.change(1,"add",single(edited,"999999.SZ")));
        assertEquals(edited, service.list(1));
        var removed = service.change(1, "remove", single(edited, "000001.SH"));
        var restored = service.change(1, "add", single(removed, "000001.SH"));
        assertEquals("指数", restored.items().get(1).remark());
        assertFalse(restored.items().get(1).pinned());
    }

    @Test void importChecksFullSymbolsAgainstSharedDirectory() {
        var client = mock(FuyaoClient.class);
        when(client.directory(0, 1000)).thenReturn(List.of(
                new Security("000001.SZ", "平安银行", "a-share"),
                new Security("600519.SH", "贵州茅台", "a-share"),
                new Security("510300.SH", "沪深300ETF", "etf")));
        var reference = new MarketReference(client, Clock.systemUTC());
        try {
            assertTrue(reference.supportsWatchlist(List.of("000001.SH", "000001.SZ", "600519.SH")));
            assertFalse(reference.supportsWatchlist(List.of("600519.SZ", "510300.SH")));
            verify(client, times(1)).directory(0, 1000);
        } finally {
            reference.close();
        }
    }

    @Test void concurrentLastSlot() throws Exception {
        var input = IntStream.range(600000,600099).mapToObj(i -> i + ".SH").toArray(String[]::new);
        var start = service.change(1,"import",batch(service.list(1),input));
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        when(market.supportsWatchlist(anyList())).thenAnswer(i -> {
            barrier.await(5,TimeUnit.SECONDS);
            return true;
        });
        try {
            var futures = new ArrayList<Future<Integer>>();
            for (String code : List.of("600099.SH","600100.SH")) {
                futures.add(pool.submit(() -> {
                    try {
                        return service.change(1,"add",single(start,code)).items().size();
                    } catch (BusinessException e) { return e.getCode(); }
                }));
            }
            assertEquals(Set.of(100,40900), Set.of(futures.get(0).get(), futures.get(1).get()));
            var full = service.list(1);
            assertEquals(100, full.items().size());
            assertEquals(40901, assertThrows(BusinessException.class,
                    () -> service.change(1,"add",single(full,"600111.SH"))).getCode());
        } finally {
            pool.shutdownNow();
        }
    }
}
