package com.hui.signaldeck.security;

import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.model.entity.User;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.lang.annotation.*;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** 在反序列化、鉴权查库和解读缓存读取前计次。只使用容器提供的对端地址。 */
@Component
public final class RequestGate implements WebMvcConfigurer, HandlerInterceptor {
    public enum Route { REGISTER, AI }

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Guard { Route value(); }

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final Bucket registrations, registrationTotal, addresses, accounts;

    public RequestGate(@Value("${security.registration.ip-minute:3}") int regMinute,
                       @Value("${security.registration.ip-day:10}") int regDay,
                       @Value("${security.registration.global-minute:60}") int regGlobal,
                       @Value("${security.ai.ip-minute:10}") int aiMinute,
                       @Value("${security.ai.ip-day:100}") int aiDay,
                       @Value("${security.ai.account-minute:10}") int accountMinute) {
        registrations = new Bucket(regMinute, regDay);
        registrationTotal = new Bucket(regGlobal, Integer.MAX_VALUE);
        addresses = new Bucket(aiMinute, aiDay);
        accounts = new Bucket(accountMinute, Integer.MAX_VALUE);
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                      Object handler) throws IOException {
        if (request.getDispatcherType() != DispatcherType.REQUEST || !(handler instanceof HandlerMethod method))
            return true;
        Guard guard = method.getMethodAnnotation(Guard.class);
        if (guard == null) return true;
        var session = request.getSession(false);
        Object login = session == null ? null : session.getAttribute(UserConstant.USER_LOGIN_STATE);
        Long user = login instanceof User u ? u.getId() : null;
        if (allow(guard.value(), request.getRemoteAddr(), user, System.currentTimeMillis())) return true;

        response.setHeader("Cache-Control", "no-store");
        response.setCharacterEncoding("UTF-8");
        if (guard.value() == Route.REGISTER) {
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":42900,\"data\":null,\"message\":\"注册请求过多，请稍后再试。\"}");
        } else {
            response.setContentType("text/event-stream");
            response.getWriter().write("event:failure\ndata:请求较多，请稍后再试。\n\n");
        }
        return false;
    }

    synchronized boolean allow(Route route, String ip, Long user, long now) {
        long day = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate().toEpochDay();
        if (route == Route.REGISTER)
            return registrations.take(ip, now, day) && registrationTotal.take("*", now, day);
        return addresses.take(ip, now, day) && (user == null || accounts.take(user.toString(), now, day));
    }

    // 计数器有上界。满载时拒绝陌生键，不驱逐仍有效的配额。
    private static final class Bucket {
        private static final int MAX_KEYS = 20_000;
        private final Map<String, Usage> entries = new HashMap<>();
        private final int minute, daily;
        private long nextSweep;
        Bucket(int minute, int daily) {
            if (minute < 1 || daily < 1) throw new IllegalArgumentException("请求额度须为正数");
            this.minute = minute;
            this.daily = daily;
        }

        boolean take(String key, long now, long day) {
            if (now >= nextSweep) {
                entries.values().removeIf(u -> (u.day != day || daily == Integer.MAX_VALUE)
                        && (u.recent.isEmpty() || u.recent.getLast() <= now - 60_000));
                nextSweep = now + 60_000;
            }
            if (entries.size() >= MAX_KEYS && !entries.containsKey(key)) return false;
            var usage = entries.computeIfAbsent(key, ignored -> new Usage());
            if (day != usage.day) {
                usage.day = day;
                usage.count = 0;
            }
            while (!usage.recent.isEmpty() && usage.recent.getFirst() <= now - 60_000)
                usage.recent.removeFirst();
            if (usage.count >= daily || usage.recent.size() >= minute) return false;
            usage.count++;
            usage.recent.addLast(now);
            return true;
        }
    }

    private static final class Usage {
        long day;
        int count;
        final ArrayDeque<Long> recent = new ArrayDeque<>();
    }
}
