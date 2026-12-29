package com.hui.signaldeck.security;

import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 单实例入口 QPS。先执行 RequestGate，避免单个超限来源挤占业务组额度。 */
@Component
public final class RequestFlow implements WebMvcConfigurer, HandlerInterceptor, AutoCloseable {
    enum Group {
        REGISTER("register"), LOGIN("login"), AI("ai"), MARKET("market"), NEWS("news");

        final String resource;
        Group(String name) { resource = "signaldeck.entry." + name; }

        FlowRule rule(int qps) {
            if (qps < 1) throw new IllegalArgumentException(resource + " 的 QPS 必须为正整数");
            return new FlowRule(resource).setGrade(RuleConstant.FLOW_GRADE_QPS).setCount(qps);
        }
    }

    private static final String COVER = "/market/news/cover";
    private final List<FlowRule> rules;

    public RequestFlow(@Value("${signaldeck.sentinel.enabled:true}") boolean enabled,
                       @Value("${signaldeck.sentinel.flow.enabled:true}") boolean flowEnabled,
                       @Value("${signaldeck.sentinel.flow.register-qps:5}") int register,
                       @Value("${signaldeck.sentinel.flow.login-qps:20}") int login,
                       @Value("${signaldeck.sentinel.flow.ai-qps:10}") int ai,
                       @Value("${signaldeck.sentinel.flow.market-qps:100}") int market,
                       @Value("${signaldeck.sentinel.flow.news-qps:60}") int news) {
        rules = enabled && flowEnabled ? List.of(Group.REGISTER.rule(register), Group.LOGIN.rule(login),
                Group.AI.rule(ai), Group.MARKET.rule(market), Group.NEWS.rule(news)) : List.of();
        if (rules.isEmpty()) return;
        // FlowRuleManager 只提供整表加载。合并本模块的五个保留名称，保留其他模块的规则。
        synchronized (FlowRuleManager.class) {
            var merged = new ArrayList<>(FlowRuleManager.getRules());
            merged.removeIf(old -> rules.stream().anyMatch(r -> r.getResource().equals(old.getResource())));
            merged.addAll(rules);
            FlowRuleManager.loadRules(merged);
        }
    }

    @PreDestroy
    @Override public void close() {
        if (rules.isEmpty()) return;
        synchronized (FlowRuleManager.class) {
            var remaining = new ArrayList<>(FlowRuleManager.getRules());
            if (remaining.removeIf(old -> rules.stream().anyMatch(r -> r == old)))
                FlowRuleManager.loadRules(remaining);
        }
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        if (!rules.isEmpty()) registry.addInterceptor(this).order(10);
    }

    // 只读 Spring 已匹配的路由模板，避免原始路径、上下文前缀、查询参数影响资源归属。
    static Group group(String pattern) {
        return switch (pattern) {
            case "/user/register" -> Group.REGISTER;
            case "/user/login" -> Group.LOGIN;
            case "/ai/technical", "/selection/explain" -> Group.AI;
            case "/market/news", "/market/news/detail", COVER -> Group.NEWS;
            default -> pattern.startsWith("/market/") ? Group.MARKET : null;
        };
    }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                       Object handler) throws IOException {
        if (rules.isEmpty() || request.getDispatcherType() != DispatcherType.REQUEST
                || "OPTIONS".equals(request.getMethod()) || !(handler instanceof HandlerMethod)
                || !(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String pattern))
            return true;
        var group = group(pattern);
        if (group == null) return true;
        // 只计准入，SSE 连接时长和外部服务故障由原会话及 UpstreamGuard 管理。
        try (var entry = SphU.entry(group.resource, EntryType.IN)) {
            return true;
        } catch (BlockException blocked) {
            response.setHeader("Cache-Control", "no-store");
            if (COVER.equals(pattern)) {
                response.setStatus(429);
                return false;
            }
            response.setCharacterEncoding("UTF-8");
            if (group == Group.AI) {
                response.setContentType("text/event-stream");
                response.getWriter().write("event:failure\ndata:请求较多，请稍后再试。\n\n");
            } else {
                response.setContentType("application/json");
                response.getWriter().write("{\"code\":42900,\"data\":null,\"message\":\"请求较多，请稍后再试。\"}");
            }
            return false;
        }
    }
}
