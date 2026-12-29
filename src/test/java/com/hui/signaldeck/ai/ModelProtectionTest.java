package com.hui.signaldeck.ai;

import com.alibaba.csp.sentinel.slots.clusterbuilder.ClusterBuilderSlot;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.integration.UpstreamGuard;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.selection.CombinedSelection;
import com.hui.signaldeck.selection.SelectionScore;
import com.hui.signaldeck.service.impl.IndustrySelection;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.AsyncEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.hui.signaldeck.integration.UpstreamGuard.Resource.MODEL;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class ModelProtectionTest {
    private final UpstreamGuard guard = new UpstreamGuard(true,60000,1,0.5,30);
    private final AiLedger ledger = mock(AiLedger.class);
    private final TechnicalFacts facts = mock(TechnicalFacts.class);
    private final AtomicInteger requests = new AtomicInteger();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch respond = new CountDownLatch(1);
    private HttpServer server;
    private AnalysisController controller;
    private MockMvc mvc;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            requests.incrementAndGet();
            entered.countDown();
            try { respond.await(10,TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            byte[] data = "{\"error\":{\"message\":\"temporary\",\"type\":\"server_error\"}}".getBytes(UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(503,data.length);
            try (var out = exchange.getResponseBody()) { out.write(data); }
        });
        server.start();
        when(facts.collect("600519.SH")).thenReturn(new TechnicalFacts.Report(
                Map.of("日线",Map.of("MA5",123)),Map.of()));
        when(ledger.reserve(anyLong(),any(),anyLong())).thenReturn("ticket");
        when(ledger.fits(anyString())).thenReturn(true);
        controller = new AnalysisController(facts,true,"local-test","http://127.0.0.1:" + server.getAddress().getPort(),
                "deepseek-flash",1400,20,3,5,10,2,"",ledger);
        controller.protection(guard);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach void stop() {
        respond.countDown();
        controller.close();
        server.stop(0);
        guard.close();
    }

    private MvcResult generate() throws Exception {
        return mvc.perform(post("/ai/technical").sessionAttr(UserConstant.USER_LOGIN_STATE, User.builder().id(1L).build())
                .contentType("application/json").content("{\"code\":\"600519.SH\",\"focus\":\"overview\"}")).andReturn();
    }

    private static String output(MvcResult result) throws Exception {
        result.getAsyncResult(10000);
        return result.getResponse().getContentAsString(UTF_8);
    }

    @Test void oneOutageBlocksGenerationButNotVerifiedCache() throws Exception {
        respond.countDown();
        assertTrue(output(generate()).contains("event:failure"));
        assertTrue(output(generate()).contains("event:fallback"));
        var selection = mock(IndustrySelection.class);
        var db = mock(SelectionMapper.class);
        var metrics = new SelectionScore.Metrics(59.18,55.94,52.05,52.68,32.42,25.89,.365,.99,6.02,5.79,.8);
        var pick = new IndustrySelection.Pick("600519.SH","测试",1,
                new SelectionScore(8,null,metrics,List.of(),List.of(),List.of(),List.of()));
        when(selection.detail("batch","600519.SH")).thenReturn(new IndustrySelection.Detail(
                "batch","886042.TI","2026-01-01",2,pick,List.of()));
        var api = MockMvcBuilders.standaloneSetup(new SelectionController(selection,controller,db,mock(CombinedSelection.class))).build();
        var request = post("/selection/explain").sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(2L).build())
                .contentType("application/json").content("{\"runId\":\"batch\",\"code\":\"600519.SH\"}");
        for (int i=0; i<2; i++) {
            var miss = output(api.perform(request).andReturn());
            assertTrue(miss.contains("event:fallback"),miss);
        }
        when(db.cached("batch","600519.SH","v3")).thenReturn("中期均线持续上移。仍需留意回撤风险。若跌破均线则依据减弱。");
        var hit = output(api.perform(request).andReturn());
        assertTrue(hit.contains("event:done") && hit.contains("回撤风险"),hit);
        verify(ledger,times(1)).reserve(anyLong(),any(),anyLong());
        assertEquals(1,requests.get());
    }

    @Test void invalidMetricFailsBeforeDispatchAndReleasesSession() throws Exception {
        when(facts.collect("600519.SH")).thenReturn(new TechnicalFacts.Report(
                Map.of("日线",Map.of("收",44.22,"成交量股",-1)),Map.of()));
        for (int i=0; i<2; i++) {
            var body = output(generate());
            assertTrue(body.contains("event:failure") && body.contains("本次数据未通过输入检查。"));
            assertFalse(body.contains("INVALID_FACTS") || body.contains("event:delta"));
        }
        verify(ledger,times(2)).settle("ticket",AiLedger.Outcome.FAILURE,false,null);
        verify(ledger,never()).fits(anyString());
        assertEquals(0,requests.get());
    }

    @Test void localRejectionLogsOnlyCategoriesAndDoesNotTripModel() throws Exception {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(InputFailure.class);
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try {
            when(ledger.fits(anyString())).thenReturn(false,true,true);
            controller.reviewers(List.of((stage,text) -> false));
            for (String reason : List.of("INPUT_TOO_LARGE","REVIEWER_DENIED","REVIEWER_ERROR")) {
                if (reason.equals("REVIEWER_ERROR"))
                    controller.reviewers(List.of((stage,text) -> { throw new IllegalStateException("private " + text); }));
                var body = output(generate());
                assertTrue(body.contains("event:failure") && body.contains("本次数据未通过输入检查。"));
                assertFalse(body.contains(reason) || body.contains("private"));
                assertEquals(1,events.list.size());
                var entry = events.list.remove(0);
                assertEquals("AI input rejected operation=TECHNICAL stage=DISPATCH reason=" + reason,entry.getFormattedMessage());
                assertNull(entry.getThrowableProxy());
            }
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
        verify(ledger,times(3)).settle("ticket",AiLedger.Outcome.FAILURE,false,null);
        try (var call = guard.call(MODEL)) { assertTrue(call.tryEnter()); }
        assertEquals(0,requests.get());
    }

    @ParameterizedTest @ValueSource(booleans = {true,false})
    void timeoutCountsAsFaultButDisconnectDoesNot(boolean timeout) throws Exception {
        var result = generate();
        assertTrue(entered.await(8,TimeUnit.SECONDS));
        var node = ClusterBuilderSlot.getClusterNode("signaldeck.deepseek.generate");
        assertEquals(1,node.curThreadNum());
        var async = (MockAsyncContext) result.getRequest().getAsyncContext();
        var event = new AsyncEvent(async,result.getRequest(),result.getResponse(),new IOException("disconnected"));
        for (var listener : async.getListeners()) {
            if (timeout) listener.onTimeout(event);
            else listener.onError(event);
            listener.onComplete(event);
        }
        assertEquals(0,node.curThreadNum());
        verify(ledger).settle("ticket",AiLedger.Outcome.CANCELLED,true,null);
        try (var call = guard.call(MODEL)) { assertEquals(!timeout,call.tryEnter()); }
    }
}
