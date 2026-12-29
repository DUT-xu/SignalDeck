package com.hui.signaldeck.integration.fuyao;

import com.hui.signaldeck.integration.UpstreamGuard;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.hui.signaldeck.integration.fuyao.FuyaoClient.NewsEndpoint.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class FuyaoProtectionTest {
    private static final String OK = "{\"code\":0,\"data\":{\"item\":[]}}";
    private static final List<String> CODES = List.of("600519.SH");
    private final AtomicInteger requests = new AtomicInteger();
    private final UpstreamGuard guard = new UpstreamGuard(true,60000,1,0.5,30);
    private volatile String body = OK;
    private volatile int status = 200;
    private HttpServer server;
    private FuyaoClient client;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = body.getBytes(UTF_8);
            exchange.getResponseHeaders().set("Retry-After","30");
            exchange.sendResponseHeaders(status,bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        client = new FuyaoClient("http://127.0.0.1:" + server.getAddress().getPort(),true,"local-test",Duration.ofSeconds(3));
        client.protection(guard);
    }

    @AfterEach void stop() {
        server.stop(0);
        guard.close();
    }

    @Test void newsAndSnapshotFailuresAreIsolatedFromOtherResources() {
        status = 503;
        assertThrows(FuyaoFailure.class, () -> client.news(FLASH,Map.of()));
        status = 200;
        assertThrows(FuyaoFailure.class, () -> client.news(ARTICLE,Map.of()));
        assertEquals(1,requests.get());
        body = "{\"code\":0,\"data\":{\"item\":[null]}}";
        assertThrows(FuyaoFailure.class, () -> client.snapshot(false,CODES));
        body = OK;
        var blocked = assertThrows(FuyaoFailure.class, () -> client.snapshot(false,CODES));
        assertTrue(blocked.canUseStale());
        assertEquals(2,requests.get());
        client.history(false,CODES,"1d",1,2,"pre");
        client.directory(0,10);
        assertEquals(4,requests.get());
    }

    @Test void badRequestDoesNotTripButTimeoutDoes() {
        status = 400;
        assertThrows(FuyaoFailure.class, () -> client.snapshot(false,CODES));
        status = 408;
        assertThrows(FuyaoFailure.class, () -> client.news(FLASH,Map.of()));
        status = 200;
        client.snapshot(false,CODES);
        assertThrows(FuyaoFailure.class, () -> client.news(FLASH,Map.of()));
        assertEquals(3,requests.get());
    }

    @Test void permissionBusinessAndRateLimitsKeepTheirExistingScope() {
        status = 403;
        assertFalse(assertThrows(FuyaoFailure.class, () -> client.search("test",1)).canUseStale());
        status = 200;
        assertThrows(FuyaoFailure.class, () -> client.search("test",1));
        client.directory(0,10);
        assertEquals(2,requests.get());
        body = "{\"code\":3001}";
        assertFalse(assertThrows(FuyaoFailure.class, () -> client.snapshot(false,CODES)).canUseStale());
        body = OK;
        client.snapshot(false,CODES);
        status = 429;
        assertTrue(assertThrows(FuyaoFailure.class, () -> client.news(FLASH,Map.of())).canUseStale());
        assertThrows(FuyaoFailure.class, () -> client.snapshot(false,CODES));
        assertEquals(5,requests.get());
        try (var call = guard.call(UpstreamGuard.Resource.NEWS)) { assertTrue(call.tryEnter()); }
    }
}
