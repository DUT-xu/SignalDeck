package com.hui.signaldeck.security;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.hui.signaldeck.integration.UpstreamGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;

import static com.hui.signaldeck.security.RequestFlow.Group.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"security.registration.ip-minute=1","selection.enabled=true","selection.warm-boards="})
@TestPropertySource("classpath:market-test.properties")
class RequestFlowMvcTest {
    @Autowired WebApplicationContext context;
    private MockMvc mvc;
    private List<FlowRule> original;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        original = FlowRuleManager.getRules();
    }

    @AfterEach void restore() { FlowRuleManager.loadRules(original); }

    // 测试时将单个资源的容量固定为零，避免 MVC 初始化跨越秒级统计窗口。
    private void block(RequestFlow.Group group) {
        var rules = new ArrayList<>(original);
        assertTrue(rules.removeIf(r -> group.resource.equals(r.getResource())));
        rules.add(group.rule(1).setCount(0));
        FlowRuleManager.loadRules(rules);
    }

    @Test void registerAndLoginAreIsolatedAndGateChecksSourceFirst() throws Exception {
        block(REGISTER);
        mvc.perform(post("/api/user/register").contextPath("/api").contentType("application/json").content("{"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value(42900)).andExpect(jsonPath("$.message").value("请求较多，请稍后再试。"));
        mvc.perform(post("/user/register").contentType("application/json").content("{"))
                .andExpect(jsonPath("$.message").value("注册请求过多，请稍后再试。"));
        mvc.perform(post("/user/login").contentType("application/json").content("{}"))
                .andExpect(jsonPath("$.code").value(40000));
        block(LOGIN);
        mvc.perform(post("/user/login").contentType("application/json").content("{"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(42900));
        mvc.perform(get("/user/get/login")).andExpect(jsonPath("$.code").value(40100));
        assertNull(RequestFlow.group("/user/logout"));
    }

    @Test void bothAiRoutesFailBeforeBodyParsingAndDoNotTripUpstream() throws Exception {
        block(AI);
        for (var path : List.of("/ai/technical","/selection/explain")) {
            mvc.perform(post(path).contentType("application/json").content("{"))
                    .andExpect(status().isOk()).andExpect(request().asyncNotStarted())
                    .andExpect(content().contentTypeCompatibleWith("text/event-stream"))
                    .andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(content().string("event:failure\ndata:请求较多，请稍后再试。\n\n"));
        }
        try (var call = context.getBean(UpstreamGuard.class).call(UpstreamGuard.Resource.MODEL)) {
            assertTrue(call.tryEnter());
        }
        assertNull(RequestFlow.group("/selection/boards"));
        assertNull(RequestFlow.group("/watchlist"));
    }

    @Test void groupLimitsProtectAllMarketRoutesAndSeparateNews() throws Exception {
        block(MARKET);
        for (var path : List.of("trading-day","overview","sectors","sectors/heatmap","sectors/detail",
                "search","industries","valuation","quotes","bars")) {
            mvc.perform(get("/market/" + path)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.code").value(42900));
        }
        mvc.perform(get("/market/news")).andExpect(jsonPath("$.code").value(40100));
        block(NEWS);
        mvc.perform(get("/market/overview")).andExpect(jsonPath("$.code").value(40100));
        for (var path : List.of("/market/news","/market/news/detail")) {
            mvc.perform(get(path)).andExpect(jsonPath("$.code").value(42900));
        }
        mvc.perform(get("/market/news/cover").param("file","demo.jpg"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(content().bytes(new byte[0]));
    }
}
