package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.integration.fuyao.FuyaoData.Candle;
import com.hui.signaldeck.mapper.ValidationMapper;
import com.hui.signaldeck.selection.*;
import com.hui.signaldeck.selection.StrategyValidation.*;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import static com.hui.signaldeck.service.impl.MarketReference.SHANGHAI;
import static com.hui.signaldeck.selection.StrategyValidation.*;

@Slf4j
@Service
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class ValidationJob {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final MarketServiceImpl market;
    private final IndustrySelection selection;
    private final FinancialPilot pilot;
    private final ValidationMapper db;
    private final TransactionTemplate tx;
    private final List<String> boards;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean();

    public ValidationJob(MarketServiceImpl market, IndustrySelection selection, FinancialPilot pilot,
                         ValidationMapper db, TransactionTemplate tx,
                         @Value("${selection.validation-boards:}") String configured) {
        this.market=market;
        this.selection=selection;
        this.pilot=pilot;
        this.db=db;
        this.tx=tx;
        boards=Arrays.stream(configured.split(",")).map(String::strip)
                .filter(s -> s.matches("[0-9]{6}[.]TI")).distinct().toList();
    }

    @PreDestroy void close() { worker.shutdownNow(); }

    /** 独立队列避开 Spring 调度线程。晚间两次补跑只补缺失批次，不在次日重建昨日信号。 */
    @Scheduled(cron="0 10 16,19,22 * * MON-FRI",zone="Asia/Shanghai")
    public void trigger() {
        if (boards.isEmpty() || !running.compareAndSet(false,true)) return;
        worker.execute(() -> {
            try { run(Clock.system(SHANGHAI)); }
            catch (RuntimeException e) { log.error("策略验证任务异常",e); }
            finally { running.set(false); }
        });
    }

    void run(Clock clock) {
        var now = LocalDateTime.now(clock);
        var day = now.toLocalDate();
        if (now.toLocalTime().isBefore(LocalTime.of(15,15))) return;
        var sessions = market.reference().calendar().orElseThrow().stream()
                .filter(d -> !d.isAfter(day)).sorted().toList();
        if (sessions.isEmpty() || !sessions.get(sessions.size()-1).equals(day)) return;
        var history = sessions.subList(Math.max(0,sessions.size()-61),sessions.size());
        // 先登记全行业技术榜。财报首次同步时间较长，个别行业失败不能阻塞其他技术榜留档。
        for (var board : boards) {
            if (!today(clock,day)) return;
            try {
                if (db.frozen(board,day)!=null) continue;
                var report = selection.scheduled(board,history);
                if (report == null) {
                    log.warn("技术榜未就绪 {} {}",board,day);
                    continue;
                }
                var batch = StrategyValidation.freeze(report,pilot.samples(report),null);
                if (today(clock,day)) db.freeze(batch.id(),board,day,JSON.writeValueAsString(batch));
            } catch (DuplicateKeyException duplicate) {
                log.debug("批次已登记 {} {}",board,day);
            } catch (RuntimeException ex) { log.warn("技术榜留档失败 {}",board,ex); }
        }
        try { settle(sessions); }
        catch (RuntimeException ex) { log.warn("历史批次结算失败 {}",day,ex); }
        for (var board : boards) {
            if (!today(clock,day)) return;
            try {
                String json = db.frozen(board,day);
                if (json==null) continue;
                var batch = JSON.readValue(json,Batch.class);
                if (finalMode(batch)) continue;
                var report = pilot.latest(board);
                if (report==null || !report.runId().equals(batch.id())) continue;
                var r = pilot.compare(report);
                var better = StrategyValidation.freeze(report,pilot.samples(report),r);
                tx.executeWithoutResult(status -> {
                    db.lock(batch.id());
                    var current = JSON.readValue(db.frozen(board,day),Batch.class);
                    if (!finalMode(current) && today(clock,day))
                        db.upgrade(batch.id(),JSON.writeValueAsString(better));
                });
            } catch (RuntimeException ex) { log.warn("综合榜留档失败 {}",board,ex); }
        }
    }

    private static boolean today(Clock clock,LocalDate day) {
        return !Thread.currentThread().isInterrupted() && LocalDate.now(clock).equals(day);
    }
    private static boolean finalMode(Batch b) {
        return "COMBINED".equals(b.mode()) || "FINANCIAL_SECTOR".equals(b.mode());
    }

    private record Due(Batch batch,List<LocalDate> days,List<Integer> windows) {}

    /** 同行业的多个到期日合并取数，每只股票只拉一次完整前复权序列，分母与分子使用同一复权基准。 */
    void settle(List<LocalDate> calendar) {
        var day = calendar.get(calendar.size()-1);
        var byBoard = new TreeMap<String,List<Due>>();
        for (var raw : db.open(day)) {
            var batch = JSON.readValue(raw,Batch.class);
            int pos = Collections.binarySearch(calendar,batch.day());
            if (pos<0) continue;
            var future = calendar.subList(pos+1,calendar.size());
            var checked = db.checked(batch.id(),day);
            var windows = WINDOWS.stream().filter(h -> h<=future.size() && !checked.contains(h)).toList();
            if (!windows.isEmpty()) byBoard.computeIfAbsent(batch.board(),k -> new ArrayList<>())
                    .add(new Due(batch,future,windows));
        }
        byBoard.forEach((board,due) -> {
            if (Thread.currentThread().isInterrupted()) return;
            try {
                var from = due.get(0).days().get(0);
                var codes = due.stream().flatMap(d -> d.batch().stocks().stream()).map(Stock::code).distinct().sorted().toList();
                var prices = new HashMap<String,Map<LocalDate,Candle>>();
                load(prices,List.of(INDEX),from,day);
                load(prices,List.of(board),from,day);
                for (int i=0;i<codes.size();i+=10)
                    load(prices,codes.subList(i,Math.min(i+10,codes.size())),from,day);
                for (var item : due) {
                    for (int h : item.windows()) save(item,h,prices,day);
                }
            } catch (RuntimeException ex) { log.warn("结算失败 {} {}",board,day,ex); }
        });
    }

    private void load(Map<String,Map<LocalDate,Candle>> prices,List<String> codes,LocalDate from,LocalDate to) {
        market.history().selectionDays(codes,from,to).forEach((code,bars) ->
                prices.put(code,bars.stream().collect(Collectors.toMap(
                        c -> Instant.ofEpochMilli(c.date_ms()).atZone(SHANGHAI).toLocalDate(),c -> c))));
    }

    private void save(Due due,int h,Map<String,Map<LocalDate,Candle>> prices,LocalDate day) {
        String id = due.batch().id();
        tx.executeWithoutResult(status -> {
            db.lock(id);
            if (db.checked(id,day).contains(h)) return;
            String raw = db.performance(id,h);
            var previous = raw == null ? null : JSON.readValue(raw,Window.class);
            var window = measure(due.batch(),due.days(),h,prices,previous);
            // 超过最长窗口再留二十个交易日核验缺口；届时仍缺失的股票保留原因，永不记作零收益。
            boolean done = window.pending().isEmpty() || due.days().size()>=80;
            db.save(id,h,day,done,JSON.writeValueAsString(window));
            db.summarize(id,h,JSON.writeValueAsString(stats(due.batch(),window)));
        });
    }
}
