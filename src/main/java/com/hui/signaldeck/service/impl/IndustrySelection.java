package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.*;
import com.hui.signaldeck.exception.*;
import com.hui.signaldeck.integration.fuyao.*;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.model.entity.SelectionRun;
import com.hui.signaldeck.selection.SelectionScore;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static com.hui.signaldeck.service.impl.MarketReference.SHANGHAI;

@Slf4j
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class IndustrySelection {
    public static final String VERSION = "V1-research";
    public record Pick(String code, String name, int rank, SelectionScore score) {}
    public record Detail(String runId, String board, String date, double benchmark, Pick stock, List<Candle> candles) {}
    public record Report(String runId, String board, String name, String date, String strategy, double benchmark,
                         int total, int excluded, int missing, int scored, double coverage, Map<String,Integer> gaps,
                         List<Pick> candidates, List<Pick> filtered) {}
    public record View(String state, String targetDate, Report published, Report withheld,
                       Long publishedAt, boolean tradingToday, long cutoffAt) {}
    private record Snapshot(String state, String targetDate, Report published, Report withheld) {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final MarketServiceImpl market;
    private final FuyaoClient client;
    private final SelectionMapper db;
    private final TransactionTemplate tx;
    // 每次只生成一个行业，避免后台任务占满看盘请求的上游并发槽。
    private final ExecutorService worker = new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(6));
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private final Cache<String,Snapshot> failures = Caffeine.newBuilder().maximumSize(500).expireAfterWrite(Duration.ofMinutes(10)).build();
    private final Cache<Long,java.util.concurrent.atomic.AtomicInteger> starts = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public IndustrySelection(MarketServiceImpl market, FuyaoClient client, SelectionMapper db, TransactionTemplate tx) {
        this.market = market;
        this.client = client;
        this.db = db;
        this.tx = tx;
    }

    @PreDestroy void close() { worker.shutdownNow(); }
    public Map<String,String> boards() { return market.reference().sectors("industry"); }

    /** 批处理与页面共用发布键，后台不占用真实用户的启动配额。仅生成指定交易日的榜单。 */
    Report scheduled(String board,List<LocalDate> days) {
        if (days.size()!=61) return null;
        String date = days.get(60).toString();
        String key = board + ":" + date + ":" + VERSION;
        if (!active.add(key)) return null;
        try {
            String saved = db.latest(board,VERSION);
            if (saved != null) {
                var report = JSON.readValue(saved,Report.class);
                if (date.equals(report.date())) return report;
            }
            String name = boards().get(board);
            if (name == null) return null;
            var report = generate(board,name,days,key);
            return report.scored()>=10 && report.coverage()>=.9 ? report : null;
        } finally {
            active.remove(key);
        }
    }

    public Detail detail(String id, String code) {
        String json = db.detail(id,code);
        if (json == null) throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        return JSON.readValue(json, Detail.class);
    }

    public View read(String board, long user) {
        if (!board.matches("[0-9]{6}\\.TI")) throw new BusinessException(ErrorCode.PARAMS_ERROR);
        var now = ZonedDateTime.now(SHANGHAI);
        var today = now.toLocalDate();
        var cutoff = today.atTime(15,15).atZone(SHANGHAI);
        var calendar = market.reference().calendar().orElse(Set.of());
        var snapshot = resolve(board,user,calendar,now.isBefore(cutoff) ? today.minusDays(1) : today);
        var created = snapshot.published == null ? null : db.publishedAt(snapshot.published.runId());
        return new View(snapshot.state,snapshot.targetDate,snapshot.published,snapshot.withheld,
                created == null ? null : created.getTime(),calendar.contains(today),cutoff.toInstant().toEpochMilli());
    }

    private Snapshot resolve(String board, long user, Set<LocalDate> calendar, LocalDate cut) {
        String saved = db.latest(board, VERSION);
        Report old = saved == null ? null : JSON.readValue(saved,Report.class);
        var days = calendar.stream()
                .filter(d -> !d.isAfter(cut)).sorted(Comparator.reverseOrder()).limit(61).sorted().toList();
        if (days.size() < 61 || days.get(60).isBefore(cut.minusDays(15))) return new Snapshot("UNAVAILABLE",null,old,null);
        String date = days.get(60).toString();
        if (old != null && old.date.equals(date)) return new Snapshot("READY",date,old,null);
        String key = board + ":" + date + ":" + VERSION;
        var failed = failures.getIfPresent(key);
        if (failed != null) return failed;
        String name;
        try { name = boards().get(board); }
        catch (FuyaoFailure ex) { return new Snapshot("UNAVAILABLE",date,old,null); }
        if (name == null) throw new BusinessException(ErrorCode.PARAMS_ERROR);
        if (active.add(key)) {
            try {
                if (starts.get(user, u -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet() > 4) {
                    active.remove(key);
                    return new Snapshot("BUSY",date,old,null);
                }
                worker.execute(() -> {
                    try {
                        // 另一个请求可能刚完成发布，入队后再次检查。
                        if (db.selectCountByQuery(com.mybatisflex.core.query.QueryWrapper.create().eq("published_key",key)) > 0) return;
                        var report = generate(board,name,days,key);
                        if (report.scored < 10 || report.coverage < .9)
                            failures.put(key,new Snapshot("LOW_COVERAGE",date,old,report));
                    } catch (RuntimeException ex) {
                        log.warn("行业筛选暂不可用 {} {}",key,ex.getClass().getSimpleName());
                        failures.put(key,new Snapshot("UNAVAILABLE",date,old,null));
                    } finally { active.remove(key); }
                });
            } catch (RejectedExecutionException ex) {
                active.remove(key);
                return new Snapshot("BUSY",date,old,null);
            }
        }
        return new Snapshot("GENERATING",date,old,null);
    }

    /** 旧批次只保存了技术候选的 K 线。补取新增候选时核对整组指标，避免复权变化造成图文不符。 */
    public Detail withCandles(Detail detail) {
        if (!detail.candles().isEmpty()) return detail;
        var end = LocalDate.parse(detail.date());
        var code = detail.stock().code();
        var bars = market.history().selectionDays(List.of(code),end.minusDays(130),end).get(code);
        if (bars == null || bars.size() < 61) throw FuyaoFailure.unavailable();
        var recent = bars.subList(bars.size()-61,bars.size());
        if (!SelectionScore.calculate(recent,detail.benchmark()).metrics().equals(detail.stock().score().metrics()))
            throw FuyaoFailure.unavailable();
        return new Detail(detail.runId(),detail.board(),detail.date(),detail.benchmark(),detail.stock(),recent);
    }

    /** 不以缺失 K 线推断停牌。所有无法确认的数据均进入缺口统计。 */
    Report generate(String board, String name, List<LocalDate> days, String key) {
        LocalDate start = days.get(0), end = days.get(60);
        var index = market.history().selectionDays(List.of(board),start,end).get(board);
        if (!aligned(index,days,false)) throw FuyaoFailure.unavailable();
        double benchmark = (index.get(60).close_price().doubleValue()/index.get(40).close_price().doubleValue()-1)*100;
        var members = new TreeMap<String,String>();
        for (Security s : client.constituents(board)) {
            if (s.thscode() == null || !s.thscode().matches("[0-9]{6}\\.(SH|SZ|BJ)")) throw FuyaoFailure.unavailable();
            members.putIfAbsent(s.thscode(),Objects.toString(s.name(),""));
        }
        if (members.isEmpty()) throw FuyaoFailure.unavailable();
        var directory = market.reference().stockDirectory();
        var gaps = new TreeMap<String,Integer>();
        var rows = new ArrayList<SelectionMapper.Row>();
        var codes = new ArrayList<String>();
        int excluded = 0;
        for (var code : members.keySet()) {
            String title = directory.get(code);
            if (warning(title) || warning(members.get(code))) {
                excluded++;
                skip(rows,gaps,code,members.get(code),"风险警示或退市标记");
            } else if (title == null || title.isBlank() || MarketReference.index(code)) {
                skip(rows,gaps,code,members.get(code),"身份待核验");
            } else codes.add(code);
        }
        var scores = new ArrayList<Pick>();
        var series = new HashMap<String,List<Candle>>();
        for (int i=0; i<codes.size(); i+=10) {
            if (Thread.currentThread().isInterrupted()) throw FuyaoFailure.unavailable();
            var batch = codes.subList(i, Math.min(i+10,codes.size()));
            var data = market.history().selectionDays(batch,start,end);
            for (String code : batch) {
                var bars = data.get(code);
                if (!aligned(bars,days,true)) {
                    skip(rows,gaps,code,directory.get(code),bars == null ? "行情缺组" : "日线不连续或价量异常");
                    continue;
                }
                scores.add(new Pick(code,directory.get(code),0,SelectionScore.calculate(bars,benchmark)));
                series.put(code,bars);
            }
        }
        scores.sort(Comparator.comparingDouble((Pick p) -> p.score.raw()).reversed()
                .thenComparingDouble(p -> p.score.metrics().drawdown()).thenComparing(Pick::code));
        int expected = members.size()-excluded;
        double coverage = expected == 0 ? 0 : (double)scores.size()/expected;
        boolean publish = scores.size() >= 10 && coverage >= .9;
        String id = UUID.randomUUID().toString();
        var picks = new ArrayList<Pick>();
        var filtered = new ArrayList<Pick>();
        int rank = 0;
        for (var p : scores) {
            var pick = new Pick(p.code,p.name,++rank,p.score);
            boolean risk = !p.score.exclusions().isEmpty();
            boolean eligible = publish && !risk && p.score.raw() >= 7 && picks.size() < 5;
            if (eligible) picks.add(pick);
            if (publish && risk) filtered.add(pick);
            // 技术分低于 6 时，即使财报满分也达不到综合榜的 7 分门槛。
            var detail = new Detail(id,board,end.toString(),benchmark,pick,
                    publish && !risk && p.score.raw() >= 6 ? series.get(p.code) : List.of());
            rows.add(new SelectionMapper.Row(p.code,eligible,JSON.writeValueAsString(detail)));
        }
        var report = new Report(id,board,name,end.toString(),VERSION,benchmark,members.size(),excluded,
                expected-scores.size(),scores.size(),coverage,gaps,picks,filtered);
        var run = new SelectionRun();
        run.setId(id);
        run.setBoard(board);
        run.setStrategy(VERSION);
        run.setTradeDay(end);
        run.setState(publish ? "READY" : "LOW_COVERAGE");
        run.setPublishedKey(publish ? key : null);
        run.setSummaryJson(JSON.writeValueAsString(report));
        // 网络请求全部结束后才开事务，读者只能看到完整批次。
        tx.executeWithoutResult(status -> {
            db.insertSelective(run);
            for (int i=0;i<rows.size();i+=50) db.saveRows(id,rows.subList(i,Math.min(i+50,rows.size())));
        });
        return report;
    }

    private static boolean warning(String name) {
        return name != null && name.toUpperCase(Locale.ROOT).replace(" ","").matches("([*＊]?S?ST.*|.*退.*)");
    }

    private static void skip(List<SelectionMapper.Row> rows, Map<String,Integer> gaps,String code,String name,String reason) {
        gaps.merge(reason,1,Integer::sum);
        rows.add(new SelectionMapper.Row(code,false,JSON.writeValueAsString(Map.of("name",name,"reason",reason))));
    }

    private static boolean positive(BigDecimal n) {
        return n != null && n.signum() > 0 && Double.isFinite(n.doubleValue());
    }

    private static boolean aligned(List<Candle> bars,List<LocalDate> days,boolean stock) {
        if (bars == null || bars.size()!=61) return false;
        for (int i=0;i<61;i++) {
            var c = bars.get(i);
            if (!Instant.ofEpochMilli(c.date_ms()).atZone(SHANGHAI).toLocalDate().equals(days.get(i))
                    || !positive(c.close_price())) return false;
            if (stock && (!positive(c.open_price()) || !positive(c.low_price()) || !positive(c.high_price())
                    || !positive(c.turnover()) || !positive(c.volume())
                    || c.low_price().compareTo(c.open_price().min(c.close_price())) > 0
                    || c.high_price().compareTo(c.open_price().max(c.close_price())) < 0)) return false;
        }
        return true;
    }
}
