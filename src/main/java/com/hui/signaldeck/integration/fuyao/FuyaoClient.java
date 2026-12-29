package com.hui.signaldeck.integration.fuyao;

import com.hui.signaldeck.integration.UpstreamGuard;
import com.hui.signaldeck.integration.UpstreamGuard.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import static com.hui.signaldeck.integration.fuyao.FuyaoData.*;

/** 同花顺 REST 客户端。统一管理服务端密钥、并发上限、响应解析和限流等待。 */
@Component
@Slf4j
public class FuyaoClient {
    private static final String BASE = "https://fuyao.aicubes.cn";
    private static final String STOCK = "/api/a-share/prices/";
    private static final String FINANCE = "/api/a-share/financials/";

    /** 同时覆盖最近已披露期、上一年同期及披露窗口内的新一期。 */
    public JsonNode financials(String code, String report) {
        var query = Map.of("thscode", code, "period", "quarterly", "limit", 8);
        return JSON.createObjectNode()
                .set("income", financialRequest("income-statements", query))
                .set("cash", financialRequest("cash-flow-statements", query))
                .set("indicators", financialRequest("indicators", Map.of("thscode", code, "report", report)));
    }

    // 财报后台同步独立限速，不占用普通行情请求的并发许可等待。
    private synchronized JsonNode financialRequest(String endpoint, Map<String, ?> params) {
        try {
            Thread.sleep(510);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw FuyaoFailure.unavailable();
        }
        return request(FINANCE + endpoint, params);
    }
    private static final String INDEX = "/api/a-share-index/prices/";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final RestClient http;
    private UpstreamGuard protection = UpstreamGuard.disabled();

    @Autowired(required = false)
    void protection(UpstreamGuard protection) { this.protection = protection; }

    // 路径由客户端的固定端点构造，归并为有限的业务资源。
    private static Resource resource(String path) {
        if (path.startsWith("/api/news/")) return Resource.NEWS;
        if (path.startsWith(FINANCE)) return Resource.FINANCE;
        if (path.startsWith(STOCK) || path.startsWith(INDEX))
            return path.endsWith("/snapshot") ? Resource.SNAPSHOT : Resource.HISTORY;
        return Resource.REFERENCE;
    }
    private final boolean enabled;
    private final Semaphore slots = new Semaphore(2, true);
    private final Map<String, Long> deniedUntil = new ConcurrentHashMap<>();
    private final AtomicLong cooldown = new AtomicLong();

    @Autowired
    public FuyaoClient(@Value("${fuyao.enabled:false}") boolean enabled,
                       @Value("${fuyao.api-key:}") String key) {
        this(BASE, enabled, key, Duration.ofSeconds(4));
    }

    // 仅在包内开放地址和超时参数，便于契约测试接入本地 HTTP 服务。生产构造器固定使用官方地址。
    FuyaoClient(String base, boolean enabled, String key, Duration readTimeout) {
        this.enabled = enabled && !key.isBlank();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(readTimeout);
        this.http = RestClient.builder().baseUrl(base).requestFactory(factory)
                .defaultHeader("X-api-key", this.enabled ? key.trim() : "")
                .defaultHeader(HttpHeaders.ACCEPT, "application/json").build();
        if (enabled && !this.enabled) log.warn("行情模块缺少密钥，已禁用");
    }

    public boolean enabled() {
        return enabled;
    }

    public List<Security> search(String keyword, int limit) {
        return get("/api/meta/tickers/search", Map.of("q", keyword, "limit", limit,
                "asset_type", "a-share,a-share-index"), Security.class).item();
    }

    public List<Security> sectorCatalog(String tag) {
        return get("/api/a-share-index/catalog/ths-index-list", Map.of("tag", tag), Security.class).item();
    }

    public List<Security> constituents(String code) {
        return get("/api/a-share-index/constituents/ths-stock-list", Map.of("thscode", code), Security.class).item();
    }

    public List<Security> directory(int offset, int limit) {
        return get("/api/meta/tickers/list", Map.of("asset_type", "a-share",
                "offset", offset, "limit", limit), Security.class).item();
    }

    /** 个股反查接口使用单数 thscode，支持逗号分隔的完整代码。 */
    public List<StockIndices> industries(List<String> codes) {
        if (codes.isEmpty() || codes.size() > 100) throw new IllegalArgumentException("invalid batch");
        return get("/api/a-share-index/constituents/ths-index-list-by-stock",
                Map.of("thscode", String.join(",", codes), "type", "industry"), StockIndices.class).item();
    }

    public List<TradingDay> calendar(LocalDate start, LocalDate end) {
        return get("/api/a-share/calendar/trading-days", Map.of(
                "start_date", start.format(DateTimeFormatter.BASIC_ISO_DATE),
                "end_date", end.format(DateTimeFormatter.BASIC_ISO_DATE)), TradingDay.class).item();
    }

    public Page<ValuationRow> valuation(String code) {
        return get("/api/a-share/valuations/snapshot", Map.of("thscodes", code), ValuationRow.class);
    }

    public Page<Price> snapshot(boolean index, List<String> codes) {
        // 个股快照省略代码会进入全市场分页模式，空自选列表不能发给上游。
        if (codes.isEmpty()) throw new IllegalArgumentException("empty snapshot");
        return get((index ? INDEX : STOCK) + "snapshot",
                Map.of("thscodes", String.join(",", codes)), Price.class);
    }

    public List<Group> history(boolean index, List<String> codes, String interval,
                               long start, long end, String adjust) {
        if (codes.isEmpty() || codes.size() > 10) throw new IllegalArgumentException("invalid batch");
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("thscodes", String.join(",", codes));
        query.put("interval", interval);
        query.put("start", start);
        query.put("end", end);
        // 指数没有复权语义，不能把个股默认的前复权参数带到指数接口。
        if (!index) query.put("adjust", adjust);
        return get((index ? INDEX : STOCK) + "historical-batch", query, Group.class).item();
    }

    /** 权限不足只暂停对应接口，触发限流则暂停整个客户端，避免其他接口继续消耗同一密钥的额度。 */
    private void checkAccess(String path) {
        if (!enabled) throw new FuyaoFailure(2001);
        long now = System.currentTimeMillis();
        if (deniedUntil.getOrDefault(path, 0L) > now) throw new FuyaoFailure(2003);
        if (cooldown.get() > now) throw new FuyaoFailure(4001);
    }

    /**
     * 上游 HTTP 200 仍可能携带非零业务码，HTTP 429 也可能没有 JSON 响应体。
     * 先处理 HTTP 状态，再检查业务码和 data 结构，最后按端点类型解析记录。
     */
    private JsonNode request(String path, Map<String, ?> params) {
        return request(path, params, Function.identity());
    }

    private <T> T request(String path, Map<String, ?> params, Function<JsonNode, T> decode) {
        checkAccess(path);
        try {
            if (!slots.tryAcquire(1, TimeUnit.SECONDS)) throw FuyaoFailure.unavailable();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw FuyaoFailure.unavailable();
        }
        long started = System.nanoTime();
        try {
            // 等待并发许可期间，其他请求可能已经触发限流或权限暂停。
            checkAccess(path);
            try (var call = protection.call(resource(path))) {
                if (!call.tryEnter()) throw FuyaoFailure.unavailable();
                try {
                    return decode.apply(exchange(path, params));
                } catch (FuyaoFailure ex) {
                    if (ex.serviceFailure()) call.failed();
                    throw ex;
                } catch (RuntimeException ex) {
                    if (!Thread.currentThread().isInterrupted()) call.failed();
                    log.warn("Fuyao {} request failed ({})", path, ex.getClass().getSimpleName());
                    throw FuyaoFailure.unavailable();
                }
            }
        } finally {
            slots.release();
            log.debug("Fuyao {} elapsedMs={}", path, (System.nanoTime() - started) / 1_000_000);
        }
    }

    private JsonNode exchange(String path, Map<String, ?> params) {
        return http.get().uri(builder -> {
            UriBuilder uri = builder.path(path);
            params.forEach((k, v) -> uri.queryParam(k, "{" + k + "}"));
            return uri.build(params);
        }).exchange((request, response) -> {
            int status = response.getStatusCode().value();
            if (status == 429) throw failure(path, 4001, response.getHeaders());
            if (status == 401 || status == 403) throw failure(path, 2003, response.getHeaders());
            if (response.getStatusCode().is4xxClientError() && status != 408) throw FuyaoFailure.requestRejected();
            if (!response.getStatusCode().is2xxSuccessful()) throw FuyaoFailure.unavailable();
            JsonNode body = JSON.readTree(response.getBody());
            if (!body.path("code").isIntegralNumber()) throw FuyaoFailure.unavailable();
            int code = body.path("code").asInt(-1);
            String requestId = body.path("request_id").asString("");
            if (!requestId.matches("[A-Za-z0-9_\\-]{1,100}")) requestId = "-";
            log.debug("Fuyao path={} status={} code={} requestId={} count={}", path, status, code,
                    requestId, params.containsKey("thscodes") ? params.get("thscodes").toString().split(",").length : 0);
            if (code != 0) throw failure(path, code, response.getHeaders());
            JsonNode data = body.path("data");
            if (!data.isObject()) throw FuyaoFailure.unavailable();
            return data;
        });
    }

    private <T> Page<T> get(String path, Map<String, ?> params, Class<T> type) {
        return request(path, params, data -> page(data, type));
    }

    private <T> Page<T> page(JsonNode data, Class<T> type) {
        if (!data.path("item").isArray()) throw FuyaoFailure.unavailable();
        try {
            Page<T> page = JSON.convertValue(data, JSON.getTypeFactory().constructParametricType(Page.class, type));
            if (page.item().stream().anyMatch(Objects::isNull)) throw FuyaoFailure.unavailable();
            return page;
        } catch (IllegalArgumentException e) {
            throw FuyaoFailure.unavailable();
        }
    }

    // 资讯列表返回 items 和各自的游标，详情返回对象。仅允许访问已接入的固定路径。
    public enum NewsEndpoint {
        FLASH("flash/list"), REFRESH("flash/refresh"), ARTICLE("article/detail"),
        MOVES("anomaly/analysis"), NOTICES("notice/list"), NOTICE("notice/detail"), TOPICS("topic/hot-list");

        private final String path;
        NewsEndpoint(String path) { this.path = "/api/news/" + path; }
    }

    public JsonNode news(NewsEndpoint endpoint, Map<String, ?> params) {
        return request(endpoint.path, params);
    }

    // 限流冷却由行情和资讯共享，并发响应取最晚恢复时间。权限失败只暂停对应路径。
    private FuyaoFailure failure(String path, int code, HttpHeaders headers) {
        if (code == 4001) {
            long until = retryAt(headers.getFirst(HttpHeaders.RETRY_AFTER));
            cooldown.accumulateAndGet(until, Math::max);
        } else if (code == 2001 || code == 2003) {
            deniedUntil.put(path, System.currentTimeMillis() + 300_000);
            log.warn("Fuyao access denied path={} code={}", path, code);
        }
        return new FuyaoFailure(code);
    }

    /** Retry-After 可表示等待秒数或 HTTP 日期。返回允许再次请求的绝对时间（毫秒）。 */
    private static long retryAt(String header) {
        long now = System.currentTimeMillis();
        if (header != null) {
            try {
                if (header.matches("[0-9]{1,9}")) return now + Long.parseLong(header) * 1000L;
                long date = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
                if (date > now) return date;
            } catch (DateTimeParseException ignored) {
                // 响应头无法解析时使用下方的随机等待时间，减少多个实例同时重试。
            }
        }
        return now + ThreadLocalRandom.current().nextLong(30_000, 35_001);
    }
}
