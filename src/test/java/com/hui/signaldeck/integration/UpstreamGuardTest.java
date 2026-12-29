package com.hui.signaldeck.integration;

import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.clusterbuilder.ClusterBuilderSlot;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.hui.signaldeck.integration.UpstreamGuard.Resource.*;
import static org.junit.jupiter.api.Assertions.*;

class UpstreamGuardTest {
    @Test void configuredThresholdAndUnrelatedRules() {
        String foreign = "other.sample";
        DegradeRuleManager.setRulesForResource(foreign,Set.of(new DegradeRule(foreign).setCount(10).setTimeWindow(2)));
        try (var guard = new UpstreamGuard(true,60000,5,0.5,30)) {
            assertTrue(DegradeRuleManager.hasConfig(foreign));
            for (var resource : UpstreamGuard.Resource.values()) {
                var rule = DegradeRuleManager.getRulesOfResource(resource.key).iterator().next();
                assertEquals(5,rule.getMinRequestAmount());
                assertEquals(60000,rule.getStatIntervalMs());
                assertEquals(0.5,rule.getCount());
                assertEquals(30,rule.getTimeWindow());
            }
            for (int i=0; i<5; i++) {
                try (var call = guard.call(MODEL)) {
                    assertTrue(call.tryEnter());
                    if (i%2 == 0) call.failed();
                }
            }
            assertFalse(guard.call(MODEL).tryEnter());
            try (var disabled = UpstreamGuard.disabled().call(MODEL);
                 var news = guard.call(NEWS)) {
                assertTrue(disabled.tryEnter());
                assertTrue(news.tryEnter());
            }
        } finally {
            assertTrue(DegradeRuleManager.hasConfig(foreign));
            DegradeRuleManager.setRulesForResource(foreign,null);
        }
        assertFalse(DegradeRuleManager.hasConfig(MODEL.key));
    }

    @Test void equalRatioDoesNotOpen() {
        try (var guard = new UpstreamGuard(true,60000,2,0.5,30)) {
            for (boolean failure : new boolean[]{false,true,true}) {
                try (var call = guard.call(FINANCE)) {
                    assertTrue(call.tryEnter());
                    if (failure) call.failed();
                }
            }
            assertFalse(guard.call(FINANCE).tryEnter());
        }
    }

    @Test void halfOpenOneProbeReopensOnErrorThenRecovers() throws Exception {
        try (var guard = new UpstreamGuard(true,60000,1,0.5,1)) {
            try (var call = guard.call(HISTORY)) {
                assertTrue(call.tryEnter());
                call.failed();
            }
            for (boolean retryFails : new boolean[]{true,false}) {
                assertFalse(guard.call(HISTORY).tryEnter());
                Thread.sleep(1100);
                var probe = guard.call(HISTORY);
                assertTrue(probe.tryEnter());
                assertFalse(guard.call(HISTORY).tryEnter());
                var node = ClusterBuilderSlot.getClusterNode(HISTORY.key);
                assertEquals(1,node.curThreadNum());
                CompletableFuture.runAsync(() -> {
                    if (retryFails) probe.failed();
                    probe.close();
                    probe.close();
                }).get(3,TimeUnit.SECONDS);
                assertEquals(0,node.curThreadNum());
            }
            try (var next = guard.call(HISTORY)) { assertTrue(next.tryEnter()); }
        }
    }

    @Test void invalidLimitsFailAtStartup() {
        assertThrows(IllegalArgumentException.class,() -> new UpstreamGuard(true,0,2,0.5,1));
        assertThrows(IllegalArgumentException.class,() -> new UpstreamGuard(true,1000,0,0.5,1));
        assertThrows(IllegalArgumentException.class,() -> new UpstreamGuard(true,1000,2,Double.NaN,1));
        assertThrows(IllegalArgumentException.class,() -> new UpstreamGuard(true,1000,2,1.1,1));
        assertThrows(IllegalArgumentException.class,() -> new UpstreamGuard(true,1000,2,0.5,0));
    }
}
