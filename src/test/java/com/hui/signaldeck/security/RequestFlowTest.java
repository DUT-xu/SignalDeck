package com.hui.signaldeck.security;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.csp.sentinel.slots.clusterbuilder.ClusterBuilderSlot;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.util.ArrayList;
import java.util.List;

import static com.hui.signaldeck.security.RequestFlow.Group.*;
import static org.junit.jupiter.api.Assertions.*;

class RequestFlowTest {
    private final List<FlowRule> original = FlowRuleManager.getRules();

    @AfterEach void restore() {
        FlowRuleManager.loadRules(original);
    }

    private static FlowRule rule(String key) {
        return FlowRuleManager.getRules().stream().filter(r -> key.equals(r.getResource())).findFirst().orElseThrow();
    }

    @Test void preservesUnrelatedRulesAndValidatesBeforeInstalling() {
        var other = new FlowRule("other.flow").setCount(7);
        FlowRuleManager.loadRules(List.of(other));
        assertThrows(IllegalArgumentException.class, () -> new RequestFlow(true,true,1,1,1,1,0));
        assertEquals(List.of(other),FlowRuleManager.getRules());
        try (var flow = new RequestFlow(true,true,2,3,4,5,6)) {
            assertEquals(6,FlowRuleManager.getRules().size());
            int expected = 2;
            for (var group : RequestFlow.Group.values()) {
                var rule = rule(group.resource);
                assertEquals(RuleConstant.FLOW_GRADE_QPS,rule.getGrade());
                assertEquals(expected++,rule.getCount());
            }
            var current = new ArrayList<>(FlowRuleManager.getRules());
            current.add(new FlowRule("late.module").setCount(9));
            FlowRuleManager.loadRules(current);
        }
        assertEquals(2,FlowRuleManager.getRules().size());
        assertEquals(7,rule("other.flow").getCount());
        assertEquals(9,rule("late.module").getCount());
    }

    @Test void switchesAndDispatchTypesSkipFlow() throws Exception {
        var handler = new HandlerMethod(this,getClass().getDeclaredMethod("switchesAndDispatchTypesSkipFlow"));
        var req = new MockHttpServletRequest("POST","/user/login");
        req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,"/user/login");
        try (var on = new RequestFlow(true,true,1,1,1,1,1);
             var off = new RequestFlow(true,false,1,1,1,1,1);
             var allOff = new RequestFlow(false,true,1,1,1,1,1)) {
            FlowRuleManager.loadRules(List.of(LOGIN.rule(1).setCount(0)));
            assertFalse(on.preHandle(req,new MockHttpServletResponse(),handler));
            assertTrue(off.preHandle(req,new MockHttpServletResponse(),handler));
            assertTrue(allOff.preHandle(req,new MockHttpServletResponse(),handler));
            req.setDispatcherType(DispatcherType.ASYNC);
            assertTrue(on.preHandle(req,new MockHttpServletResponse(),handler));
            req.setDispatcherType(DispatcherType.REQUEST);
            req.setMethod("OPTIONS");
            assertTrue(on.preHandle(req,new MockHttpServletResponse(),handler));
        }
    }

    @Test void qpsThresholdReleasesEntryAndRecovers() throws Exception {
        var handler = new HandlerMethod(this,getClass().getDeclaredMethod("qpsThresholdReleasesEntryAndRecovers"));
        var req = new MockHttpServletRequest("POST","/api/user/login");
        req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,"/user/login");
        try (var flow = new RequestFlow(true,true,1,2,1,1,1)) {
            // 规则切换不会清空同一 JVM 中先前测试的秒级统计。
            Thread.sleep(1100);
            assertTrue(flow.preHandle(req,new MockHttpServletResponse(),handler));
            assertTrue(flow.preHandle(req,new MockHttpServletResponse(),handler));
            assertFalse(flow.preHandle(req,new MockHttpServletResponse(),handler));
            assertEquals(0,ClusterBuilderSlot.getClusterNode(LOGIN.resource).curThreadNum());
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,"/market/quotes");
            assertTrue(flow.preHandle(req,new MockHttpServletResponse(),handler));
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,"/user/login");
            Thread.sleep(1100);
            assertTrue(flow.preHandle(req,new MockHttpServletResponse(),handler));
        }
    }
}
