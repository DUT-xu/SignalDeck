package com.hui.signaldeck.security;

import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.model.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static com.hui.signaldeck.security.RequestGate.Route.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {"security.registration.ip-minute=1", "security.ai.account-minute=1",
        "selection.enabled=true","selection.warm-boards="})
@TestPropertySource("classpath:market-test.properties")
class RequestGateTest {
    @Autowired WebApplicationContext context;

    @Test void windowsAndIdentity() {
        var gate = new RequestGate(1,2,2,2,3,1);
        assertTrue(gate.allow(REGISTER,"a",null,0));
        assertFalse(gate.allow(REGISTER,"a",null,59999));
        assertTrue(gate.allow(REGISTER,"b",null,59999));
        assertFalse(gate.allow(REGISTER,"c",null,59999));
        assertTrue(gate.allow(REGISTER,"a",null,60000));
        assertFalse(gate.allow(REGISTER,"a",null,120000));
        assertTrue(gate.allow(REGISTER,"a",null,86400000));
        assertTrue(gate.allow(AI,"a",1L,0));
        assertFalse(gate.allow(AI,"b",1L,0));
        assertTrue(gate.allow(AI,"a",2L,0));
        assertFalse(gate.allow(AI,"a",3L,0));
        assertTrue(gate.allow(AI,"a",1L,60000));
        assertFalse(gate.allow(AI,"a",2L,120000));
        assertTrue(gate.allow(AI,"a",2L,86400000));
    }

    @Test @Transactional
    void registrationAndLoginRemainIndependent() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var form = """
                {"userAccount":"gateTest","userPassword":"fakePass01","checkPassword":"fakePass01"}
                """;
        var registration = mvc.perform(post("/user/register").contentType("application/json").content(form))
                .andReturn().getResponse().getContentAsString(UTF_8);
        assertTrue(registration.contains("\"code\":0"),registration);
        var denied = mvc.perform(post("/user/register").header("X-Forwarded-For","192.0.2.28")
                .contentType("application/json").content(form)).andReturn().getResponse().getContentAsString(UTF_8);
        assertTrue(denied.contains("42900"), denied);
        var login = mvc.perform(post("/user/login").contentType("application/json").content(form))
                .andReturn().getResponse().getContentAsString(UTF_8);
        assertTrue(login.contains("\"code\":0"));
        assertFalse(login.contains("fakePass01"));
    }

    @Test void gateRunsBeforeBothAiHandlersAndBodyBinding() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var sessionUser = User.builder().id(123456L).build();
        // 先用完账号窗口，随后提交不可解析的正文，必须在解析、查库、外呼前返回 SSE。
        assertTrue(context.getBean(RequestGate.class).allow(AI,"other",sessionUser.getId(),System.currentTimeMillis()));
        for (var path : new String[]{"/ai/technical","/selection/explain"}) {
            var response = mvc.perform(post(path).sessionAttr(UserConstant.USER_LOGIN_STATE,sessionUser)
                    .contentType("application/json").content("{")).andReturn().getResponse();
            assertTrue(response.getContentType().startsWith("text/event-stream"));
            assertTrue(response.getContentAsString(UTF_8).contains("event:failure"));
        }
    }
}
