package com.hui.signaldeck.selection;

import com.github.benmanes.caffeine.cache.*;
import com.hui.signaldeck.exception.*;
import com.hui.signaldeck.mapper.FinancialMapper;
import com.hui.signaldeck.service.impl.IndustrySelection.*;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

@Service
@Slf4j
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class CombinedSelection {
    public record Entry(Pick stock, int rank, FinancialRanking.Row finance) {}
    public record View(String state, String runId, String period, int complete, List<Entry> entries,
                       Map<String,Double> medians, Long publishedAt) {}
    public record Evidence(Detail detail, FinancialRanking.Row row, String period, Map<String,Double> medians) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final FinancialPilot pilot;
    private final FinancialMapper db;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<String> active = new HashSet<>();
    private final Cache<Long,Boolean> starts = Caffeine.newBuilder().maximumSize(10000)
            .expireAfterWrite(Duration.ofMinutes(1)).build();
    private final Cache<String,View> failures = Caffeine.newBuilder().maximumSize(500)
            .expireAfterWrite(Duration.ofMinutes(5)).build();

    public CombinedSelection(FinancialPilot pilot, FinancialMapper db) {
        this.pilot = pilot;
        this.db = db;
    }
    @PreDestroy public void close() { worker.shutdownNow(); }

    private FinancialRanking.Result saved(String id) {
        var json = db.result(id,FinancialRanking.VERSION);
        return json == null ? null : JSON.readValue(json,FinancialRanking.Result.class);
    }

    private static View state(String state,String id) {
        return new View(state,id,null,0,List.of(),Map.of(),null);
    }

    /** GET 只查询，明确点击生成后才触发 POST。同一批次共用任务，限制全局队列和单用户启动频率。 */
    public synchronized View view(String board, String id, Long startUser) {
        var report = pilot.latest(board);
        if (report == null || !report.runId().equals(id)) return state("STALE",id);
        if (FinancialRanking.technicalOnly(report.name())) return state("FINANCIAL_SECTOR",id);
        var result = saved(id);
        if (result != null) return present(result);
        if (active.contains(id)) return state("GENERATING",id);
        var failed = failures.getIfPresent(id);
        if (failed != null) return failed;
        if (startUser == null) return state("PENDING",id);
        if (active.size() >= 3 || starts.asMap().putIfAbsent(startUser,true) != null) return state("BUSY",id);
        active.add(id);
        worker.execute(() -> {
            try {
                var r = pilot.compare(report);
                if (!"COMBINED".equals(r.mode())) failures.put(id,present(r));
            } catch (RuntimeException ex) {
                log.warn("综合榜生成失败 run={} type={}",id,ex.getClass().getSimpleName());
                failures.put(id,state("UNAVAILABLE",id));
            } finally {
                synchronized (this) { active.remove(id); }
            }
        });
        return state("GENERATING",id);
    }

    private Detail detail(String id,String code) {
        return JSON.readValue(db.detail(id,code),Detail.class);
    }

    /** 解读只允许使用冻结榜单中的真实候选，客户端无法提交指标或分数。 */
    public Evidence evidence(String id,String code) {
        var r = saved(id);
        if (r == null || !"COMBINED".equals(r.mode()) || !r.candidates().contains(code))
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        var row = r.ranking().stream().filter(x -> x.code().equals(code)).findFirst().orElseThrow();
        return new Evidence(detail(id,code),row,r.period(),medians(r));
    }

    private View present(FinancialRanking.Result r) {
        if (!"COMBINED".equals(r.mode())) return new View(r.mode(),r.runId(),r.period(),r.complete(),List.of(),Map.of(),null);
        var entries = new ArrayList<Entry>();
        for (int i=0;i<r.ranking().size();i++) {
            var row = r.ranking().get(i);
            if (r.candidates().contains(row.code()))
                entries.add(new Entry(detail(r.runId(),row.code()).stock(),i+1,row));
        }
        var created = db.publishedAt(r.runId(),FinancialRanking.VERSION);
        return new View(r.mode(),r.runId(),r.period(),r.complete(),entries,medians(r),created == null ? null : created.getTime());
    }

    private static Map<String,Double> medians(FinancialRanking.Result r) {
        Map<String,Double> medians = new HashMap<>();
        Map<String,Function<FinancialFacts,Double>> fields = Map.of("revenue",FinancialFacts::revenue,
                "profit",FinancialFacts::profit,"roe",FinancialFacts::roe,"cash",FinancialFacts::cashRatio,
                "debt",FinancialFacts::debt);
        // 与打分样本一致，剔除各指标不可比的分母，保留真实零值。
        fields.forEach((key,field) -> {
            var values = r.ranking().stream().map(row -> field.apply(row.facts()))
                    .filter(Objects::nonNull).sorted().toList();
            int n = values.size();
            if (n > 0) medians.put(key,(values.get((n-1)/2)+values.get(n/2))/2);
        });
        return Map.copyOf(medians);
    }
}
