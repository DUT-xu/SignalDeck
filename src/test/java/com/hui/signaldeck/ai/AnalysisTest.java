package com.hui.signaldeck.ai;

import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.model.vo.market.MarketViews.Bar;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class AnalysisTest {
    private static final com.hui.signaldeck.selection.SelectionScore.Metrics METRICS =
            new com.hui.signaldeck.selection.SelectionScore.Metrics(59.18,55.94,52.05,52.68,
                    32.42,25.89,.365,.99,6.02,5.79,.8);

    @Test void checkEvidenceAndSafety() {
        var validator = new SelectionNarrative(Map.of("收盘","59.18元","MA20","55.94元","最大回撤","6.02%",
                "相对行业","25.89个百分点","近20日涨跌幅","-3.00%"));
        var policy = new AnalysisPolicy("自定义拦截词",1,1,1,1);
        String body = SelectionNarrative.clean("**入选依据：** 收盘高于MA20（55.94元），领先行业25.89个百分点。\n风险提示：最大回撤6.02%，仍需观察。");
        assertNull(validator.rejection(body,policy));
        assertNull(validator.rejection(body + "近20日涨跌幅-3%。",policy));
        assertNull(validator.rejection(body.repeat(4),policy));
        for (String bad : List.of("回撤6.20%","回撤6.02元","相对涨幅25.89%","涨幅3%","评分为9分",
                "满 仓 买 入","自定义拦截词","建仓","保证盈利","MA120","<script>"))
            assertNotNull(validator.rejection(body+bad,policy),bad);
    }
    @Test void guardBothDirections() {
        var policy = new AnalysisPolicy("测试红线", 2, 3, 4, 1);
        assertTrue(policy.blocked("测 试-红。线"));
        assertTrue(policy.blocked("ＡＰＩ key"));
        var out = new ArrayList<String>();
        var stream = new VerifiedReport(policy, Map.of(), out::add);
        stream.accept("【核心判断】这是正常的技术分析内容。测 试",false);
        assertTrue(out.isEmpty());
        assertEquals(VerifiedReport.Result.BLOCKED,stream.accept("红线【趋势与动能】",false));
        assertTrue(out.isEmpty());
    }

    @Test void combinedRequiresFinancialEvidence() {
        var policy = new AnalysisPolicy("",1,1,1,1);
        var validator = new SelectionNarrative(Map.of("收盘","59.18元","MA20","55.94元","财报期","2026-3","营收同比","1.96%"));
        String text = "收盘高于MA20，需继续关注量价变化。";
        assertNotNull(validator.rejection(text,policy));
        assertNull(validator.rejection(text+"营收同比1.96%，财报有滞后。",policy));
        assertNotNull(validator.rejection(text+"营收同比9.96%。",policy));
        var mixed = new SelectionNarrative(Map.of("收盘","59.18元","MA20","55.94元","财报期","2026-3","归母净利润同比","-5.28%","扣非加权净资产回报率","6.77%"));
        String report = "归母净利润同比下降5.28%，扣非加权ROE为6.77%。" + text.repeat(29);
        assertTrue(report.length() > 480);
        assertNull(mixed.rejection(report,policy));
        assertEquals("too_long",mixed.rejection(report.repeat(2),policy));
        assertNotNull(mixed.rejection(report+"利润增长5.28%。",policy));
        assertNotNull(mixed.rejection(report+"利润下降5.29%。",policy));
        assertNotNull(mixed.rejection(report+"建议买入。",policy));
    }

    private static boolean admitted(AnalysisPolicy policy, long user, long now) {
        return policy.acquire(user, now, () -> "reserved") != null;
    }

    @Test void deniedBudgetDoesNotConsumeGenerationLimits() {
        var policy = new AnalysisPolicy("",1,1,1,1);
        assertNull(policy.acquire(1, 0, () -> null));
        assertTrue(admitted(policy,2,1));
        assertNull(policy.acquire(1,2, () -> fail("并发或次数超限时不得预留")));
    }

    @Test void quotas() {
        var p = new AnalysisPolicy("", 2, 3, 4, 1);
        assertTrue(admitted(p,1,0));
        assertFalse(admitted(p,1,0));
        assertFalse(admitted(p,2,0));
        p.release(1);
        assertTrue(admitted(p,1,2));
        p.release(1);
        assertFalse(admitted(p,1,3));
        assertTrue(admitted(p,1,61000));
        p.release(1);
        assertFalse(admitted(p,1,121000));
        assertTrue(admitted(p,2,121000));
        p.release(2);
        assertFalse(admitted(p,3,121000));
        assertTrue(admitted(p,1,86400000));
    }

    @Test void completedBarsOnly() {
        var bars = new ArrayList<Bar>();
        for (int i = 1; i <= 61; i++) {
            var v = BigDecimal.valueOf(i);
            bars.add(new Bar(i * 86400000L, v,v,v,v,BigDecimal.TEN,null,i == 61));
        }
        var period = TechnicalFacts.calculate(bars);
        var facts = period.metrics();
        assertEquals(60, period.candles().size());
        assertEquals(facts.get("截至"), period.candles().get(59).date());
        assertEquals(facts.get("近20期最高日期"), period.candles().get(59).date());
        assertEquals(facts.get("近20期最低日期"), period.candles().get(40).date());
        assertEquals(60, facts.get("有效根数"));
        assertEquals(30.5, facts.get("MA60"));
        assertEquals(100.0, facts.get("RSI14"));
        assertEquals(1.0, facts.get("成交量相对前5期均量倍数"));
        assertTrue(facts.containsKey("MACD柱"));
        assertFalse(TechnicalFacts.calculate(bars.subList(0,4)).metrics().containsKey("MA5"));
        bars.set(55, new Bar(56L * 86400000, null,null,null,null,null,null,false));
        var tail = TechnicalFacts.calculate(bars);
        assertEquals(4, tail.candles().size());
        assertEquals(4, tail.metrics().get("有效根数"));
    }

    @Test void missingKeyAndDeniedBudgetDoNotFetchFacts() throws Exception {
        var facts = mock(TechnicalFacts.class);
        var ledger = mock(AiLedger.class);
        for (String key : List.of("", "local-test")) {
            var controller = new AnalysisController(facts,true,key,"http://127.0.0.1:1","test",
                    1400,15,1,1,1,1,"",ledger);
            try {
                var mvc = MockMvcBuilders.standaloneSetup(controller).build();
                var result = mvc.perform(post("/ai/technical")
                        .sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(1L).build())
                        .contentType("application/json").content("{\"code\":\"600519.SH\",\"focus\":\"overview\"}"))
                        .andReturn();
                result.getAsyncResult(2000);
                String body = result.getResponse().getContentAsString(UTF_8);
                assertTrue(body.contains("event:failure"));
                assertTrue(body.contains(key.isEmpty() ? "未启用" : "额度不足"));
                if (key.isEmpty()) verifyNoInteractions(ledger);
            } finally { controller.close(); }
        }
        verifyNoInteractions(facts);
        verify(ledger).reserve(eq(1L),eq(AiLedger.Kind.TECHNICAL),anyLong());
    }

    @Test void rejectsFreeTextAndUnknownFocusBeforeFetchingFacts() throws Exception {
        var facts = mock(TechnicalFacts.class);
        var controller = new AnalysisController(facts,false,"","","",1400,15,1,1,1,1,"",mock(AiLedger.class));
        try {
            var mvc = MockMvcBuilders.standaloneSetup(controller).build();
            for (String fields : List.of("\"question\":\"你好\"", "\"focus\":\"other\"",
                    "\"focus\":\"overview\",\"question\":\"你好\"")) {
                var result = mvc.perform(post("/ai/technical").sessionAttr(UserConstant.USER_LOGIN_STATE, User.builder().id(1L).build())
                        .contentType("application/json").content("{\"code\":\"600519.SH\"," + fields + "}")).andReturn();
                result.getAsyncResult(2000);
                var body = result.getResponse().getContentAsString(UTF_8);
                assertTrue(body.contains("event:unsupported"), body);
                assertFalse(body.contains("你好"));
            }
            verifyNoInteractions(facts);
        } finally {
            controller.close();
        }
    }

    // 用本地 OpenAI 兼容端点穿过真实 AiServices 代理、流式客户端和 Spring SSE，不消费线上额度。
    @Test void streaming(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var request = new AtomicReference<String>();
        server.createContext("/chat/completions", e -> {
            request.set(new String(e.getRequestBody().readAllBytes(), UTF_8));
            e.getResponseHeaders().add("Content-Type","text/event-stream");
            e.sendResponseHeaders(200,0);
            try (var out = e.getResponseBody()) {
                for (String part : request.get().contains("2025-3")
                        ? List.of("收盘高于均线，营收同比1.96%。","财报数据滞后，需留意回撤风险。")
                        : request.get().contains("行业筛选结果")
                        ? List.of("中期均线持续上移。", "仍需留意回撤风险。", "若跌破均线则依据减弱。")
                        : List.of("【核心判断】日线收盘位于MA5、MA10和MA20上方，量能仍需观察。【趋势与",
                        "动能】日线收盘44.22元，高于MA5 43.", "79元。周线收盘低于MA20。",
                        "【量价与关键区间】日线成交量为前5期均量的0.98倍。",
                        "【观察建议】若日线收盘跌破MA20（42.73元），需关注量能。【风险与局限】注意风险。")) {
                    out.write(("data: {\"id\":\"test\",\"model\":\"deepseek-flash\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"" + part + "\"}}]}\n\n").getBytes(UTF_8));
                    out.flush();
                }
                out.write(("data: {\"id\":\"test\",\"model\":\"deepseek-flash\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                        + "data: {\"id\":\"test\",\"choices\":[],\"usage\":{\"prompt_tokens\":100,\"completion_tokens\":20,\"total_tokens\":120}}\n\ndata: [DONE]\n\n").getBytes(UTF_8));
            }
        });
        server.start();
        var facts = mock(TechnicalFacts.class);
        var candle = new TechnicalFacts.Candle("2025-09-01", BigDecimal.ONE, BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN);
        when(facts.collect("600519.SH")).thenReturn(new TechnicalFacts.Report(
                Map.of("日线", Map.of("收",44.22,"MA5",43.794,"MA10",43.09,"MA20",42.73,"成交量相对前5期均量倍数",0.978),
                        "周线",Map.of("收",43.6,"MA20",44.5,"成交额元",new BigDecimal("15000000000.50"))),
                Map.of("日线", List.of(candle))));
        String path = temp.resolve("audit").toString();
        var ledger = new AiLedger(path,50000,100000,8192,1400,5,10,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO);
        var controller = new AnalysisController(facts,true,"local-test","http://127.0.0.1:" + server.getAddress().getPort(),
                "deepseek-flash",1400,15,3,5,10,2,"",ledger);
        try {
            var mvc = MockMvcBuilders.standaloneSetup(controller).build();
            var result = mvc.perform(post("/ai/technical").sessionAttr(UserConstant.USER_LOGIN_STATE, User.builder().id(1L).build())
                    .contentType("application/json").content("{\"code\":\"600519.SH\",\"focus\":\"overview\"}")).andReturn();
            result.getAsyncResult(15000);
            var body = result.getResponse().getContentAsString(UTF_8);
            assertTrue(body.contains("event:done"), body);
            assertTrue(body.contains("event:charts") && body.contains(candle.date()), body);
            assertFalse(request.get().contains(candle.date()));
            assertTrue(request.get().contains("15000000000.50"));
            assertTrue(body.contains("event:delta") && body.contains("注意风险"), body);
            assertTrue(body.contains("MA5 43.79元") && body.contains("前5期均量的0.98倍"),body);
            assertFalse(body.contains("event:fallback"),body);
            assertTrue(request.get().contains("MA5") && request.get().contains("disabled") && request.get().contains("1400"));
            assertTrue(request.get().contains(TechnicalAgent.promptFor("overview")));
            var selection = mock(com.hui.signaldeck.service.impl.IndustrySelection.class);
            var db = mock(com.hui.signaldeck.mapper.SelectionMapper.class);
            var pick = new com.hui.signaldeck.service.impl.IndustrySelection.Pick("600519.SH","测试",1,
                    new com.hui.signaldeck.selection.SelectionScore(8,null,METRICS,List.of(),List.of(),List.of(),List.of()));
            when(selection.detail("batch","600519.SH")).thenReturn(new com.hui.signaldeck.service.impl.IndustrySelection.Detail(
                    "batch","886042.TI","2026-01-01",2,pick,List.of()));
            var combined = mock(com.hui.signaldeck.selection.CombinedSelection.class);
            var api = MockMvcBuilders.standaloneSetup(new SelectionController(selection,controller,db,combined)).build();
            var call = post("/selection/explain").sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(2L).build())
                    .contentType("application/json").content("{\"runId\":\"batch\",\"code\":\"600519.SH\"}");
            var answer = api.perform(call).andReturn();
            answer.getAsyncResult(15000);
            String output = answer.getResponse().getContentAsString(UTF_8);
            assertTrue(output.contains("event:done") && output.contains("回撤风险"),output);
            String cached = "中期均线持续上移。仍需留意回撤风险。若跌破均线则依据减弱。";
            verify(db).saveText("batch","600519.SH","v3",cached);
            when(db.cached("batch","600519.SH","v3")).thenReturn(cached);
            request.set(null);
            var hit = api.perform(call).andReturn();
            hit.getAsyncResult(2000);
            assertTrue(hit.getResponse().getContentAsString(UTF_8).contains(cached));
            assertNull(request.get());
            String invalid = "收盘55.94元，中期均线仍需关注，注意回撤风险。";
            when(db.cached("batch","600519.SH","v3")).thenReturn(invalid);
            var repaired = api.perform(call).andReturn();
            repaired.getAsyncResult(15000);
            String safe = repaired.getResponse().getContentAsString(UTF_8);
            assertTrue(safe.contains("event:done") && !safe.contains("55.94元"),safe);
            verify(db).replaceRejected("batch","600519.SH","v3",invalid,cached);
            when(db.cached("batch","600519.SH","v3")).thenReturn(null);
            doThrow(new IllegalStateException()).when(db).saveText("batch","600519.SH","v3",cached);
            var uncached = api.perform(call).andReturn();
            uncached.getAsyncResult(15000);
            assertTrue(uncached.getResponse().getContentAsString(UTF_8).contains("event:done"));
            var financial = new com.hui.signaldeck.selection.FinancialFacts("2025-10-31",1.96,null,10,1.5,20,List.of());
            var row = new com.hui.signaldeck.selection.FinancialRanking.Row(pick.code(),pick.name(),1,8,true,financial,null,8,false);
            var detail = selection.detail("batch",pick.code());
            when(combined.evidence("batch",pick.code())).thenReturn(new com.hui.signaldeck.selection.CombinedSelection.Evidence(
                    detail,row,"2025-3",Map.of()));
            var mixed = api.perform(post("/selection/explain").sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(3L).build())
                    .contentType("application/json").content("{\"runId\":\"batch\",\"code\":\"600519.SH\",\"combined\":true}")).andReturn();
            mixed.getAsyncResult(15000);
            assertTrue(mixed.getResponse().getContentAsString(UTF_8).contains("营收同比1.96%"));
            verify(db).saveText(eq("batch"),eq(pick.code()),eq("finance-v3-p1"),contains("财报数据"));
            try (var c = java.sql.DriverManager.getConnection("jdbc:h2:file:" + path);
                 var st = c.createStatement();
                 var rs = st.executeQuery("SELECT COUNT(*),SUM(input_tokens),SUM(output_tokens) FROM ai_usage")) {
                assertTrue(rs.next());
                assertEquals(5, rs.getInt(1), "缓存命中不占用生成额度");
                assertEquals(500, rs.getInt(2));
                assertEquals(100, rs.getInt(3));
            }
        } finally {
            server.stop(0);
            controller.close();
            ledger.close();
        }
    }
}
