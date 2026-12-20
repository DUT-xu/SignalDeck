package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.exception.ErrorCode;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.Instrument;
import lombok.extern.slf4j.Slf4j;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

@Slf4j
/** 维护首版支持的指数、个股名称和交易日历，供行情及历史查询共享。 */
final class MarketReference {
    static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    // 顺序对应市场概览、规模指数、特色指数。批量历史接口每次最多十只。
    static final List<String> INDICES = List.of(
            "000001.SH", "399001.SZ", "399006.SZ", "899050.BJ",
            "000016.SH", "000300.SH", "000905.SH", "000852.SH",
            "000688.SH", "399673.SZ");
    static final Map<String,String> NAMES = Map.of(
            "000001.SH", "上证指数", "399001.SZ", "深证成指", "399006.SZ", "创业板指", "899050.BJ", "北证50",
            "000016.SH", "上证50", "000300.SH", "沪深300", "000905.SH", "中证500", "000852.SH", "中证1000",
            "000688.SH", "科创50", "399673.SZ", "创业板50");
    private static final Pattern CODE = Pattern.compile("[0-9]{6}\\.(SH|SZ|BJ)");
    private final FuyaoClient client;
    private final Clock clock;
    private final Cache<Search, List<Instrument>> searches = Caffeine.newBuilder()
            .maximumSize(1000).expireAfterWrite(Duration.ofMinutes(5)).build();
    private final Cache<String,String> searchNames = Caffeine.newBuilder()
            .maximumSize(2000).expireAfterWrite(Duration.ofDays(1)).build();
    private final Cache<String, List<String>> industries = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(Duration.ofHours(12)).build();
    private final Cache<LocalDate, Set<LocalDate>> calendars = Caffeine.newBuilder().maximumSize(2).build();
    private final Cache<String, Map<String,String>> catalogs = Caffeine.newBuilder()
            .maximumSize(2).expireAfterWrite(Duration.ofHours(12)).build();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private volatile Map<String,String> names = Map.of();
    private volatile Instant directoryUpdated = Instant.MIN;
    private volatile Instant nextRefresh = Instant.MIN;
    private CompletableFuture<Void> directoryLoad = CompletableFuture.completedFuture(null);
    private volatile Instant calendarRetry = Instant.MIN;
    private record Search(String q, int limit) {}

    MarketReference(FuyaoClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    static BusinessException invalid() {
        return new BusinessException(ErrorCode.PARAMS_ERROR, "请检查行情查询参数");
    }

    /** 只校验并规范化完整代码的格式。不能从六位数字推断交易所，例如 000001.SH 和 000001.SZ。 */
    static String code(String raw) {
        if (raw == null) throw invalid();
        String code = raw.strip().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) throw invalid();
        return code;
    }

    /** 按个股缓存，调整自选列表时只批量补查缺项。仅明确返回的空列表代表暂无行业。 */
    Map<String, List<String>> industries(List<String> codes) {
        return industries.getAll(codes, missing -> {
            var result = new HashMap<String, List<String>>();
            for (var group : client.industries(List.copyOf(missing))) {
                if (group.thscode() == null || !missing.contains(group.thscode()) || group.index_list() == null) continue;
                var names = group.index_list().stream()
                        .filter(i -> i != null && "industry".equals(i.type()) && i.name() != null)
                        .map(i -> i.name().strip()).filter(name -> !name.isEmpty()).distinct().toList();
                result.put(group.thscode(), names);
            }
            if (result.isEmpty()) throw FuyaoFailure.unavailable();
            return result;
        });
    }

    Map<String,String> sectors(String tag) {
        if (!("industry".equals(tag) || "cn_concept".equals(tag))) throw invalid();
        return catalogs.get(tag, key -> {
            var names = new LinkedHashMap<String,String>();
            for (var item : client.sectorCatalog(key)) {
                if (item.thscode() == null || item.name() == null || item.name().isBlank()) continue;
                var code = item.thscode().strip().toUpperCase(Locale.ROOT);
                if (code.matches("[0-9]{6}\\.TI")) names.putIfAbsent(code, item.name().strip());
            }
            if (names.isEmpty()) throw FuyaoFailure.unavailable();
            return Collections.unmodifiableMap(names);
        });
    }

    /** 只允许在行业或概念目录中查到的板块，先检查已加载目录，避免重复访问上游。 */
    boolean knownSector(String code) {
        if (catalogs.asMap().values().stream().anyMatch(names -> names.containsKey(code))) return true;
        return sectors("industry").containsKey(code) || sectors("cn_concept").containsKey(code);
    }

    static boolean index(String code) {
        return NAMES.containsKey(code);
    }

    // 搜索可能同时命中同号个股和指数，按完整代码及资产类型过滤后再缓存名称。
    List<Instrument> search(String keyword, int limit) {
        if (keyword == null || keyword.isBlank() || keyword.strip().length() > 40 || limit < 1 || limit > 20)
            throw invalid();
        List<Instrument> matches = searches.get(new Search(keyword.strip(), limit), key ->
                client.search(key.q(), key.limit()).stream()
                        .filter(s -> s.thscode() != null && CODE.matcher(s.thscode()).matches())
                        .filter(s -> index(s.thscode()) ? "a-share-index".equals(s.asset_type())
                                : "a-share".equals(s.asset_type()))
                        .limit(key.limit())
                        .map(s -> new Instrument(s.thscode(), s.thscode().substring(0,6),
                                NAMES.getOrDefault(s.thscode(), s.name()), s.thscode().substring(7), s.asset_type()))
                        .toList());
        for (var item : matches) {
            if (item.name() != null) searchNames.put(item.thscode(), item.name());
        }
        return matches;
    }

    /** 快照不含中文名。首次加载代码表时先尝试使用搜索结果，仍未命中则允许返回 null。 */
    String name(String code) {
        if (index(code)) return NAMES.get(code);
        refreshDirectory();
        return names.getOrDefault(code, searchNames.getIfPresent(code));
    }

    /**
     * 按需异步刷新，避免行情请求等待全市场分页下载。
     * 所有分页获取完毕后一次性替换只读映射，失败时继续使用上一版。
     */
    private synchronized CompletableFuture<Void> refreshDirectory() {
        if (!clock.instant().isAfter(nextRefresh)) return directoryLoad;
        // 标记已有刷新任务，避免下载过程中重复提交。
        nextRefresh = Instant.MAX;
        directoryLoad = CompletableFuture.runAsync(() -> {
            try {
                var next = new HashMap<String,String>();
                int size = 1000;
                for (int i = 0; i < 50; i++) {
                    var page = client.directory(i * size, size);
                    for (var s : page) {
                        if (s.thscode() != null && s.name() != null && "a-share".equals(s.asset_type()))
                            next.put(s.thscode(), s.name());
                    }
                    if (page.size() < size) {
                        if (next.isEmpty()) throw FuyaoFailure.unavailable();
                        names = Map.copyOf(next);
                        directoryUpdated = clock.instant();
                        nextRefresh = clock.instant().plus(Duration.ofDays(1));
                        return;
                    }
                }
                throw FuyaoFailure.unavailable();
            } catch (RuntimeException failure) {
                nextRefresh = clock.instant().plusSeconds(300);
                log.warn("行情名称索引暂时无法更新");
            }
        }, loader);
        return directoryLoad;
    }

    Map<String,String> stockDirectory() {
        refreshDirectory().join();
        if (names.isEmpty() || directoryUpdated.isBefore(clock.instant().minus(Duration.ofDays(1))))
            throw FuyaoFailure.unavailable();
        return names;
    }

    boolean supportsWatchlist(List<String> codes) {
        var missing = codes.stream().filter(c -> !index(c) && !names.containsKey(c)
                && searchNames.getIfPresent(c) == null).toList();
        if (missing.isEmpty()) return true;
        // 单个未命中时用六位代码搜索，再核对交易所后缀，避免为一次添加阻塞等待全量目录。
        if (missing.size() == 1) {
            var symbol = missing.get(0);
            return search(symbol.substring(0, 6), 20).stream().anyMatch(s -> symbol.equals(s.thscode()));
        }
        // 只有首次批量导入可能需要等待目录。等待期间不持有数据库事务。
        try {
            refreshDirectory().get(12, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw FuyaoFailure.unavailable();
        } catch (TimeoutException | ExecutionException ex) {
            throw FuyaoFailure.unavailable();
        }
        if (names.isEmpty()) throw FuyaoFailure.unavailable();
        return names.keySet().containsAll(missing);
    }

    /**
     * 以查询当天为缓存键，覆盖指数历史允许的近五年窗口。
     * 空 Optional 表示日历暂时不可用。此时盘中按交易日处理，聚合线保守标为不完整。
     */
    Optional<Set<LocalDate>> calendar() {
        LocalDate today = LocalDate.now(clock);
        if (clock.instant().isBefore(calendarRetry)) return Optional.empty();
        try {
            return Optional.of(calendars.get(today, day -> {
                var days = new HashSet<LocalDate>();
                for (var row : client.calendar(day.minusYears(5), day)) {
                    if (row.date() == null) throw FuyaoFailure.unavailable();
                    days.add(LocalDate.parse(row.date(), DateTimeFormatter.BASIC_ISO_DATE));
                }
                if (days.isEmpty()) throw FuyaoFailure.unavailable();
                return Set.copyOf(days);
            }));
        } catch (FuyaoFailure | DateTimeParseException ex) {
            calendarRetry = clock.instant().plusSeconds(60);
            return Optional.empty();
        }
    }

    boolean trading(LocalDate day) {
        return calendar().map(days -> days.contains(day)).orElse(true);
    }

    void close() {
        loader.shutdownNow();
    }
}
