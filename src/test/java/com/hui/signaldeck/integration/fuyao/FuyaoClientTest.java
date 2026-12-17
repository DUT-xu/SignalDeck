package com.hui.signaldeck.integration.fuyao;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FuyaoClientTest {
    private MarketApiTest.Stub server;
    private FuyaoClient client;

    @BeforeEach void setUp() throws IOException {
        server = new MarketApiTest.Stub();
        client = server.client(Duration.ofSeconds(2));
    }

    @AfterEach void stop() { server.close(); }

    @Test void disabledAndMissingKeyAreClosed() {
        for (var disabled : List.of(new FuyaoClient(false,"dummy"), new FuyaoClient(true,""))) {
            assertFalse(disabled.enabled());
            assertThrows(FuyaoFailure.class, () -> disabled.search("test", 10));
        }
    }

    @Test void exactDecimals() {
        var page = client.snapshot(false,List.of("000001.SZ"));
        assertEquals(new BigDecimal("123456789.123456789"),page.item().get(0).turnover());
    }

    // HTTP 429 和 HTTP 200 携带业务码 4001 都应暂停同一客户端的后续请求。
    @ParameterizedTest @ValueSource(ints = {429, 4001})
    void rateLimitWithoutRetry(int code) {
        server.status = code == 429 ? 429 : 200;
        server.customBody = code == 429 ? "slow down" : "{\"code\":4001}";
        assertTrue(assertThrows(FuyaoFailure.class, () -> client.search("平安", 10)).canUseStale());
        server.status = 200;
        server.customBody = null;
        assertThrows(FuyaoFailure.class, () -> client.snapshot(true, List.of("000001.SH")));
    }

    @ParameterizedTest @ValueSource(ints = {2001,2003})
    void authorizationFailureStopsCapability(int code) {
        server.customBody = "{\"code\":" + code + ",\"message\":\"private upstream details\"}";
        var failure = assertThrows(FuyaoFailure.class, () -> client.search("平安", 10));
        assertFalse(failure.getMessage().contains("private"));
        assertFalse(failure.canUseStale());
        server.customBody = null;
        assertThrows(FuyaoFailure.class, () -> client.search("茅台", 10));
        assertNotNull(client.snapshot(true,List.of("000001.SH")));
    }

    @Test void corruptResponse() {
        for (String bad : List.of("not json","null","{}","{\"code\":0,\"data\":null}",
                "{\"code\":0,\"data\":{\"item\":[null]}}")) {
            server.customBody = bad;
            assertThrows(FuyaoFailure.class, () -> client.search("test", 1));
        }
    }

    @Test void timesOut() {
        server.delay = 500;
        var fast = server.client(Duration.ofMillis(100));
        assertThrows(FuyaoFailure.class, () -> fast.search("test", 1));
    }
}
