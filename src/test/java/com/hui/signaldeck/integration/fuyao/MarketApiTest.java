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
        if (uri.startsWith("/api/news/flash/list?")) return """
                {"code":0,"data":{"items":[{"id":"9007199254740993","seq":"9982","title":"测试快讯",
                  "create_time_ms":1796471231000,"encoded_url":"https://news.10jqka.com.cn/20261205/abc.shtml"}]}}
                """;
        if (uri.startsWith("/api/news/flash/refresh?")) return "{\"code\":0,\"data\":{\"items\":[]}}";
        if (uri.startsWith("/api/news/article/detail?")) return """
                {"code":0,"data":{"encoded_seq":"abc","title":"测试快讯","content":"<p>快讯正文</p>"}}
                """;
        if (uri.startsWith("/api/news/notice/list?")) return """
                {"code":0,"data":{"items":[{"seq":"11","title":"公司公告","date":"2026-10-23"}],
                  "next_ctime":"1.792685248233885E9"}}
                """;
        if (uri.startsWith("/api/news/notice/detail?")) return """
                {"code":0,"data":{"seq":"11","title":"公告","summary":{"items":[{"title":"要点","content":"内容"}]}}}
                """;
        if (uri.startsWith("/api/news/anomaly/analysis?")) return """
                {"code":0,"data":{"items":[{"domain":"FUTURES","analysis_id":"101"},
                {"domain":"A_SHARES","analysis_id":"102","tag_name":"放量","create_time":1796471231000,
                 "link_url":"https://flow.10jqka.com.cn/?thsHqCode=600519","key_word_list":["业绩"]}],"was_truncated":true}}
                """;
        if (uri.startsWith("/api/news/topic/hot-list")) return """
                {"code":0,"data":{"items":[
                {"id":"77","title":"专题","pin_label":"营收大增！","pinned_flag":1,"url":"javascript:alert(1)","cover":"http://u.thsi.cn/imgsrc/news/a.jpg"},
                {"id":"78","pinned_flag":1,"cover":"https://u.thsi.cn/imgsrc/news/b.webp"},
                {"id":"79","cover":null},
                {"id":"80","cover":"https://u.thsi.cn.invalid/imgsrc/news/a.jpg"},
                {"id":"81","cover":"https://u.thsi.cn/imgsrc/news/../a.jpg"},
                {"id":"82","cover":"javascript:alert(1)"}],
                "next_cursor":"p_101","has_more":true}}
                """;
        if (uri.startsWith("/api/a-share/calendar/trading-days?")) {
            rows = "{\"date\":\"20200102\"}";
        } else if (uri.startsWith("/api/meta/tickers/")) {
            rows = """
                    {"thscode":"000001.SZ","name":"平安银行","asset_type":"a-share","ticker":"000001"},
                    {"thscode":"000001.SH","name":"上证指数","asset_type":"a-share-index"},
                    {"thscode":"881101.TI","name":"板块","asset_type":"a-share-index"}
                    """;
        } else if (uri.equals("/api/a-share-index/catalog/ths-index-list?tag=industry")) {
            rows = """
                    {"thscode":"881101.TI","name":"测试行业"}
                    """;
        } else if (uri.startsWith("/api/a-share-index/constituents/ths-index-list-by-stock?")) {
            rows = """
                    {"thscode":"600519.SH","index_list":[{"thscode":"881273.TI","name":"白酒","type":"industry"},
                    {"thscode":"886042.TI","name":"测试概念","type":"cn_concept"}]},
                    {"thscode":"000001.SZ","index_list":[]}
                    """;
        } else if (uri.startsWith("/api/a-share-index/prices/snapshot?")) {
            rows = """
                    {"thscode":"881101.TI","last_price":3500,"price_change_ratio_pct":2.5,"volume":50000,"turnover":99999},
                    {"thscode":"399006.SZ","last_price":2000},
                    {"thscode":"399001.SZ","last_price":11000},
                    {"thscode":"000001.SH","last_price":3100,"price_change_ratio_pct":1.74}
                    """;
        } else if (uri.startsWith("/api/a-share/valuations/snapshot?thscodes=")) {
            rows = """
                    {"thscode":"600519.SH","pe_ttm":20,"pb_mrq":2},
                    {"thscode":"000001.SZ","pe_ttm":-7.25,"pb_mrq":null}
                    """;
        } else if (uri.startsWith("/api/a-share/prices/snapshot?")) {
            rows = """
                    {"thscode":"000001.SZ","last_price":12.34,"turnover":123456789.123456789}
                    """;
        } else if (uri.startsWith("/api/a-share-index/prices/historical-batch?")) {
            long day = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(3)
                    .atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
            rows = """
                    {"thscode":"000001.SH","item":[{"date_ms":%d,"close_price":3030}]},
                    {"thscode":"881101.TI","item":[{"date_ms":%d,"close_price":3415}]}
                    """.formatted(day, day);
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
        for (var name : List.of("news", "news/detail", "trading-day", "overview", "bars", "quotes", "industries", "search", "sectors", "sectors/heatmap", "sectors/detail")) {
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

        mvc.perform(get("/market/trading-day").session(session))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(false));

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
        for (var query : List.of("tag=region", "sort=name", "order=bad", "page=0", "size=11", "page=xyz")) {
            mvc.perform(get("/market/sectors?" + query).session(session)).andExpect(jsonPath("$.code").value(40000));
        }
        assertTrue(calls.stream().noneMatch(s -> s.contains("ths-index-list")));
        int beforeMap = calls.size();
        mvc.perform(get("/market/sectors/heatmap").session(session))
                .andExpect(jsonPath("$.data.items[0].turnover").value(99999))
                .andExpect(jsonPath("$.data.items[0].recentCloses").isEmpty());
        mvc.perform(get("/market/sectors/detail").param("code", "881101.TI").session(session))
                .andExpect(jsonPath("$.data.lastPrice").value(3500));
        assertEquals(beforeMap + 2, calls.size());
        mvc.perform(get("/market/sectors").session(session))
                .andExpect(jsonPath("$.data.tag").value("industry"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("测试行业"))
                .andExpect(jsonPath("$.data.items[0].changePct").value(2.5))
                .andExpect(jsonPath("$.data.items[0].volume").value(50000))
                .andExpect(jsonPath("$.data.items[0].turnover").value(99999))
                .andExpect(jsonPath("$.data.items[0].recentCloses[0].close").value(3415));
        assertTrue(calls.stream().anyMatch(s -> s.startsWith("/api/a-share-index/prices/historical-batch?")
                && s.contains("thscodes=881101.TI")));
        assertTrue(calls.stream().noneMatch(s -> s.contains("a-share-index") && s.contains("adjust=")));
        int beforeIndustries = calls.size();
        mvc.perform(get("/market/industries").session(session).param("codes", "000001.SH"))
                .andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/market/industries").session(session).param("codes", "000001.sz,600519.SH,600519.SH"))
                .andExpect(jsonPath("$.data['600519.SH'].length()").value(1))
                .andExpect(jsonPath("$.data['600519.SH'][0]").value("白酒"))
                .andExpect(jsonPath("$.data['000001.SZ']").isEmpty());
        mvc.perform(get("/market/industries").session(session).param("codes", "600519.SH"))
                .andExpect(jsonPath("$.data['600519.SH'][0]").value("白酒"));
        assertEquals(beforeIndustries + 1, calls.size());
        assertTrue(calls.get(beforeIndustries).contains("type=industry"));
        assertTrue(calls.get(beforeIndustries).contains("thscode=000001.SZ,600519.SH"));
        checkNews(mvc, session);
        checkWatchlist(mvc, session);
        mvc.perform(get("/market/valuation?code=000001.SZ")).andExpect(jsonPath("$.code").value(40100));
        int before = calls.size();
        mvc.perform(get("/market/valuation?code=000001.SH").session(session)).andExpect(jsonPath("$.code").value(40000));
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/market/valuation?code=000001.SZ").session(session))
                    .andExpect(jsonPath("$.data.peTtm").value(-7.25)).andExpect(jsonPath("$.data.pbMrq").isEmpty());
        }
        assertEquals(before + 1, calls.size());
        mvc.perform(post("/user/logout").session(session)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/market/overview").session(session)).andExpect(jsonPath("$.code").value(40100));
    }

    private void checkWatchlist(MockMvc mvc, MockHttpSession session) throws Exception {
        mvc.perform(get("/watchlist")).andExpect(jsonPath("$.code").value(40100));
        mvc.perform(post("/watchlist/add").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.code").value(40100));
        var result = mvc.perform(get("/watchlist").session(session))
                .andExpect(jsonPath("$.data.initialized").value(false)).andReturn();
        var root = new tools.jackson.databind.json.JsonMapper().readTree(result.getResponse().getContentAsByteArray());
        var version = root.path("data").path("version").asString();
        String payload = "{\"version\":\"" + version + "\",\"thscode\":\"000001.SZ\"}";
        mvc.perform(post("/watchlist/add").session(session).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.items[0].followPrice").value(12.34))
                .andExpect(jsonPath("$.data.items[0].assetType").value("a-share"));
        mvc.perform(post("/watchlist/remove").session(session).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(jsonPath("$.code").value(40900));
        mvc.perform(get("/watchlist").session(session)).andExpect(jsonPath("$.data.items.length()").value(1));
    }

    private void checkNews(MockMvc mvc, MockHttpSession session) throws Exception {
        int before = calls.size();
        for (var query : List.of("channel=unknown", "channel=moves&date=invalid", "channel=notices&code=000001.SH",
                "channel=flash&since=1796471231000","channel=flash&cursor=abc")) {
            mvc.perform(get("/market/news?" + query).session(session)).andExpect(jsonPath("$.code").value(40000));
        }
        assertEquals(before, calls.size());
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/market/news").session(session))
                    .andExpect(jsonPath("$.data.items[0].id").value("9007199254740993"))
                    .andExpect(jsonPath("$.data.items[0].detailId").value("abc"))
                    .andExpect(jsonPath("$.data.nextCursor").value("9982"));
        }
        assertEquals(before + 1, calls.size());
        mvc.perform(get("/market/news?cursor=9982&since=1796471231000").session(session))
                .andExpect(jsonPath("$.data.items").isEmpty());
        assertTrue(calls.stream().anyMatch(s -> s.contains("/flash/refresh?") && s.contains("seq=9982")
                && s.contains("create_time_ms=1796471231000") && s.contains("tag_id=21103")));
        mvc.perform(get("/market/news/detail?id=abc").session(session))
                .andExpect(jsonPath("$.data.title").value("测试快讯"));
        mvc.perform(get("/market/news?channel=notices").session(session)).andExpect(jsonPath("$.code").value(0));
        assertTrue(calls.stream().anyMatch(s -> s.contains("tag_id=34843")));
        mvc.perform(get("/market/news?channel=notices&code=600519.SH").session(session))
                .andExpect(jsonPath("$.data.nextCursor").value("1.792685248233885E9"));
        mvc.perform(get("/market/news/detail?kind=notice&id=11").session(session))
                .andExpect(jsonPath("$.data.content").value("要点\n内容"));
        mvc.perform(get("/market/news?channel=moves").session(session))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value("102"))
                .andExpect(jsonPath("$.data.truncated").value(true));
        mvc.perform(get("/market/news?channel=topics").session(session))
                .andExpect(jsonPath("$.data.nextCursor").value("p_101"))
                .andExpect(jsonPath("$.data.items[0].label").value("营收大增！"))
                .andExpect(jsonPath("$.data.items[1].label").value("置顶"))
                .andExpect(jsonPath("$.data.items[0].url").value(""))
                .andExpect(jsonPath("$.data.items[0].cover").value("https://u.thsi.cn/imgsrc/news/a.jpg"))
                .andExpect(jsonPath("$.data.items[1].cover").value("https://u.thsi.cn/imgsrc/news/b.webp"))
                .andExpect(jsonPath("$.data.items[2].cover").value(""))
                .andExpect(jsonPath("$.data.items[3].cover").value(""))
                .andExpect(jsonPath("$.data.items[4].cover").value(""))
                .andExpect(jsonPath("$.data.items[5].cover").value(""));
        mvc.perform(get("/market/news/cover?file=unknown.jpg")).andExpect(jsonPath("$.code").value(40100));
        mvc.perform(get("/market/news/cover?file=unknown.jpg").session(session)).andExpect(status().isNotFound());
    }

    @Test
    void publishedApiHasMarketRoutes(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/market/trading-day'].get").exists())
                .andExpect(jsonPath("$.paths['/market/overview'].get").exists())
                .andExpect(jsonPath("$.paths['/market/news'].get").exists())
                .andExpect(jsonPath("$.paths['/market/news/detail'].get").exists())
                .andExpect(jsonPath("$.paths['/market/sectors'].get").exists())
                .andExpect(jsonPath("$.paths['/market/sectors/heatmap'].get").exists())
                .andExpect(jsonPath("$.paths['/market/sectors/detail'].get").exists())
                .andExpect(jsonPath("$.paths['/market/search'].get").exists())
                .andExpect(jsonPath("$.paths['/market/quotes'].get").exists())
                .andExpect(jsonPath("$.paths['/market/industries'].get").exists())
                .andExpect(jsonPath("$.paths['/market/bars'].get").exists());
    }
}
