package com.hui.signaldeck.integration.fuyao;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用独立 H2 库和本地 HTTP 服务验证完整登录与行情链路，不依赖真实同花顺账号。 */
@SpringBootTest
@TestPropertySource("classpath:market-test.properties")
class MarketApiTest {
    private static final List<String> calls = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class LocalUpstream {
        @Bean(destroyMethod = "close")
        Stub server() throws IOException {
            return new Stub();
        }

        @Bean
        @Primary
        FuyaoClient mockFuyao(Stub stub) {
            return stub.client(Duration.ofSeconds(2));
        }
    }

    static final class Stub implements AutoCloseable {
        final HttpServer http;
        volatile int status = 200;
        volatile String customBody;
        volatile int delay;

        Stub() throws IOException {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/", exchange -> {
                try (exchange) {
                    String uri = URLDecoder.decode(exchange.getRequestURI().toString(), StandardCharsets.UTF_8);
                    calls.add(uri);
                    if (!"test-only".equals(exchange.getRequestHeaders().getFirst("X-api-key"))
                            || exchange.getRequestHeaders().containsKey("Cookie")
                            || !exchange.getRequestMethod().equals("GET")) {
                        exchange.sendResponseHeaders(401, -1);
                        return;
                    }
                    if (delay > 0) {
                        try { Thread.sleep(delay); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                    }
                    String json = customBody != null ? customBody : mockResponse(uri);
                    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            http.start();
        }

        FuyaoClient client(Duration timeout) {
            return new FuyaoClient("http://127.0.0.1:" + http.getAddress().getPort(), true, "test-only", timeout);
        }

        @Override public void close() { http.stop(0); }
    }

    // 故意打乱指数顺序，并省略一只请求的股票，验证代码匹配与部分成功时的返回结果。
    private static String mockResponse(String uri) {
        String rows;
        if (uri.startsWith("/api/meta/tickers/")) {
            rows = """
                    {"thscode":"000001.SZ","name":"平安银行","asset_type":"a-share","ticker":"000001"},
                    {"thscode":"000001.SH","name":"上证指数","asset_type":"a-share-index"},
                    {"thscode":"881101.TI","name":"板块","asset_type":"a-share-index"}
                    """;
        } else if (uri.startsWith("/api/a-share-index/prices/snapshot?")) {
            rows = """
                    {"thscode":"399006.SZ","last_price":2000},
                    {"thscode":"399001.SZ","last_price":11000},
                    {"thscode":"000001.SH","last_price":3100,"price_change_ratio_pct":1.74}
                    """;
        } else if (uri.startsWith("/api/a-share/prices/snapshot?")) {
            rows = """
                    {"thscode":"000001.SZ","last_price":12.34,"turnover":123456789.123456789}
                    """;
        } else if (uri.startsWith("/api/a-share-index/prices/historical-batch?")) {
            long day = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(3)
                    .atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
            rows = """
                    {"thscode":"000001.SH","item":[{"date_ms":%d,"close_price":3030}]}
                    """.formatted(day);
        } else if (uri.startsWith("/api/a-share/prices/historical-batch?")) {
            rows = """
                    {"thscode":"000001.SZ","timestamp":null,"item":[]}
                    """;
        } else return "{\"code\":3004,\"data\":null}";
        return """
                {"code":0,"message":"ok","request_id":"test","data":{"timestamp":1234,"total":2,"item":[%s]}}
                """.formatted(rows);
    }

    @Test
    void loginToMarket(@Autowired WebApplicationContext context) throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        calls.clear();
        for (var name : List.of("overview", "bars", "quotes", "search")) {
            mvc.perform(get("/market/" + name)).andExpect(jsonPath("$.code").value(40100));
        }
        assertTrue(calls.isEmpty());
        String credentials = """
                {"userAccount":"market_test","userPassword":"testonly123","checkPassword":"testonly123"}
                """;
        mvc.perform(post("/user/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(jsonPath("$.code").value(0));
        var login = mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(jsonPath("$.code").value(0)).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);

        mvc.perform(get("/market/search").session(session).param("q","平安&limit=50"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].ticker").value("000001"));
        mvc.perform(get("/market/overview").session(session))
                .andExpect(jsonPath("$.data.items[0].thscode").value("000001.SH"))
                .andExpect(jsonPath("$.data.items[0].changePct").value(1.74))
                .andExpect(jsonPath("$.data.items[0].recentCloses[0].close").value(3030))
                .andExpect(jsonPath("$.data.items[2].thscode").value("399006.SZ"));
        mvc.perform(get("/market/quotes").session(session).param("codes","000001.sz,000001.SH,000001.SZ,600519.SH"))
                .andExpect(jsonPath("$.data.items[0].lastPrice").value(12.34))
                .andExpect(jsonPath("$.data.items[0].name").value("平安银行"))
                .andExpect(jsonPath("$.data.items[1].lastPrice").value(3100))
                .andExpect(jsonPath("$.data.unavailableCodes[0]").value("600519.SH"));
        mvc.perform(get("/market/bars").session(session).param("code","000001.SZ")
                        .param("from","2025-01-01").param("to","2025-12-31").param("interval","1mo"))
                .andExpect(jsonPath("$.data.adjust").value("forward"))
                .andExpect(jsonPath("$.data.bars").isEmpty());
        mvc.perform(get("/market/bars").session(session).param("code","000001.SH")
                        .param("from","2025-01-01").param("to","2025-12-31").param("adjust","none"))
                .andExpect(jsonPath("$.code").value(40000));
        for (String codes : List.of("", "000001", "000001.SH,", "BAD", "000001.SH,".repeat(20)+"000001.SH")) {
            mvc.perform(get("/market/quotes").session(session).param("codes", codes))
                    .andExpect(jsonPath("$.code").value(40000));
        }
        assertEquals(1, calls.stream().filter(s -> s.contains("a-share-index/prices/snapshot")).count());
        assertEquals(1, calls.stream().filter(s -> s.contains("/a-share/prices/snapshot")).count());
        assertTrue(calls.stream().anyMatch(s -> s.contains("thscodes=000001.SZ,600519.SH")));
        assertTrue(calls.stream().anyMatch(s -> s.contains("thscodes=000001.SH,399001.SZ,399006.SZ")));
        assertTrue(calls.stream().anyMatch(s -> s.contains("interval=1mo") && s.contains("adjust=forward")
                && s.contains("start=1735660800000")));
        assertTrue(calls.stream().noneMatch(s -> s.contains("a-share-index") && s.contains("adjust=")));
        mvc.perform(post("/user/logout").session(session)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/market/overview").session(session)).andExpect(jsonPath("$.code").value(40100));
    }

    @Test
    void publishedApiHasFourMarketRoutes(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/market/overview'].get").exists())
                .andExpect(jsonPath("$.paths['/market/search'].get").exists())
                .andExpect(jsonPath("$.paths['/market/quotes'].get").exists())
                .andExpect(jsonPath("$.paths['/market/bars'].get").exists());
    }
}
