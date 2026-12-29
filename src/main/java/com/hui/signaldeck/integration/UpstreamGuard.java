package com.hui.signaldeck.integration;

import com.alibaba.csp.sentinel.AsyncEntry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.degrade.circuitbreaker.CircuitBreakerStrategy;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 每个固定资源独立熔断。禁止把股票、账号或查询参数拼进资源名。 */
@Component
public final class UpstreamGuard implements AutoCloseable {
    public enum Resource {
        MODEL("signaldeck.deepseek.generate"),
        SNAPSHOT("signaldeck.fuyao.snapshot"),
        HISTORY("signaldeck.fuyao.history"),
        REFERENCE("signaldeck.fuyao.reference"),
        FINANCE("signaldeck.fuyao.finance"),
        NEWS("signaldeck.fuyao.news");

        final String key;
        Resource(String key) { this.key = key; }
    }

    private final boolean enabled;

    public UpstreamGuard(@Value("${signaldeck.sentinel.enabled:true}") boolean enabled,
                         @Value("${signaldeck.sentinel.interval-ms:60000}") int intervalMs,
                         @Value("${signaldeck.sentinel.min-requests:5}") int minRequests,
                         @Value("${signaldeck.sentinel.error-ratio:0.5}") double ratio,
                         @Value("${signaldeck.sentinel.open-seconds:30}") int openSeconds) {
        this.enabled = enabled;
        if (!enabled) return;
        if (intervalMs <= 0 || minRequests < 1 || !(ratio > 0 && ratio <= 1)
                || openSeconds < 1 || openSeconds > Integer.MAX_VALUE / 1000)
            throw new IllegalArgumentException("请检查 signaldeck.sentinel 熔断参数");
        for (var resource : Resource.values()) {
            var rule = new DegradeRule(resource.key)
                    .setGrade(CircuitBreakerStrategy.ERROR_RATIO.getType())
                    .setStatIntervalMs(intervalMs).setMinRequestAmount(minRequests)
                    .setCount(ratio).setTimeWindow(openSeconds);
            // Sentinel 的规则表为 JVM 全局，不能用 loadRules 覆盖其他模块。
            DegradeRuleManager.setRulesForResource(resource.key, Set.of(rule));
            if (!DegradeRuleManager.getRulesOfResource(resource.key).contains(rule))
                throw new IllegalStateException("未安装熔断规则 " + resource.key);
        }
    }

    public static UpstreamGuard disabled() {
        return new UpstreamGuard(false, 0, 0, 0, 0);
    }

    public Call call(Resource resource) {
        return new Call(enabled ? resource.key : null);
    }

    @PreDestroy
    @Override public void close() {
        if (enabled) for (var resource : Resource.values())
            DegradeRuleManager.setRulesForResource(resource.key, null);
    }

    /** 一次请求对应一个句柄。异步回调可能在另一线程上关闭，禁止把原异常、URL 或响应体交给监控。 */
    public static final class Call implements AutoCloseable {
        private final String key;
        private AsyncEntry entry;
        private boolean attempted;
        private boolean blocked;

        private Call(String key) { this.key = key; }

        public synchronized boolean tryEnter() {
            if (attempted) throw new IllegalStateException("不能重复申请资源");
            attempted = true;
            if (key == null) return true;
            try {
                entry = SphU.asyncEntry(key);
                return true;
            } catch (BlockException denied) {
                blocked = true;
                return false;
            }
        }

        public boolean blocked() { return blocked; }

        public synchronized void failed() {
            if (entry != null) Tracer.traceEntry(new IllegalStateException("upstream unavailable"), entry);
        }

        @Override public synchronized void close() {
            if (entry == null) return;
            var acquired = entry;
            entry = null;
            acquired.exit();
        }
    }
}
