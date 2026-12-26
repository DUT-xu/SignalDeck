package com.hui.signaldeck.selection;

import com.hui.signaldeck.integration.fuyao.*;
import com.hui.signaldeck.mapper.*;
import com.hui.signaldeck.service.impl.IndustrySelection;
import com.hui.signaldeck.service.impl.IndustrySelection.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.time.*;
import java.util.*;

@Slf4j
@Service
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class FinancialPilot {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final FinancialMapper db;
    private final SelectionMapper runs;
    private final FuyaoClient client;
    private final String boards;

    public FinancialPilot(FinancialMapper db, SelectionMapper runs, FuyaoClient client,
                          @Value("${selection.financial-boards:}") String boards) {
        this.db = db;
        this.runs = runs;
        this.client = client;
        this.boards = boards;
    }

    /** 仅跟随配置行业当日已发布的技术榜，不通过页面请求触发上游批量取数。 */
    @Scheduled(cron="0 30 17 * * MON-FRI",zone="Asia/Shanghai")
    public void sync() {
        var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        for (String board : boards.split(",")) {
            if (!board.strip().matches("[0-9]{6}[.]TI")) continue;
            try {
                var report = latest(board.strip());
                if (report != null && report.date().equals(today.toString())) compare(report);
            } catch (RuntimeException ex) {
                log.warn("财报试算失败 {} {}",board,ex.getClass().getSimpleName());
            }
        }
    }

    public Report latest(String board) {
        String value = runs.latest(board,IndustrySelection.VERSION);
        return value == null ? null : JSON.readValue(value,Report.class);
    }

    private FinancialFacts read(String code, LocalDate end, LocalDate day) {
        String period = FinancialFacts.period(end);
        String json = db.snapshot(code,period);
        if (json == null) {
            var raw = client.financials(code,period);
            var facts = FinancialFacts.parse(raw,code,end,day);
            try {
                db.freeze(code,period,JSON.writeValueAsString(raw));
                return facts;
            } catch (DuplicateKeyException concurrent) {
                // 另一实例已写入，统一使用数据库中的首次观测。
                json = db.snapshot(code,period);
            }
        }
        return FinancialFacts.parse(JSON.readTree(json),code,end,day);
    }

    public List<Pick> samples(Report report) {
        var all = new ArrayList<Pick>();
        for (var json : db.details(report.runId())) {
            var stock = JSON.readTree(json).path("stock");
            if (stock.isObject()) all.add(JSON.treeToValue(stock,Pick.class));
        }
        if (all.size() != report.scored()) throw new IllegalStateException("技术样本数量不一致");
        return all;
    }

    public synchronized FinancialRanking.Result compare(Report report) {
        String id = report.runId();
        String cached = db.result(id,FinancialRanking.VERSION);
        if (cached != null) return JSON.readValue(cached,FinancialRanking.Result.class);
        var day = LocalDate.parse(report.date());
        var end = FinancialFacts.commonEnd(day);
        var all = samples(report);
        var facts = new HashMap<String,FinancialFacts>();
        var pending = new TreeMap<String,String>();
        for (var pick : all) {
            if (FinancialRanking.technicalOnly(report.name())) continue;
            try {
                facts.put(pick.code(),read(pick.code(),end,day));
            } catch (IllegalArgumentException invalid) {
                pending.put(pick.code(),invalid.getMessage());
            } catch (FuyaoFailure failure) {
                if (failure.canUseStale()) throw failure;
                pending.put(pick.code(),"财报接口不可用");
            }
        }
        var result = FinancialRanking.compare(report,FinancialFacts.period(end),all,facts,pending);
        // 覆盖不足允许下次补齐，成功的试算按版本冻结。
        if (!result.mode().equals("LOW_COVERAGE")) {
            try {
                db.publish(id,result.strategy(),result.period(),JSON.writeValueAsString(result));
            } catch (DuplicateKeyException concurrent) {
                return JSON.readValue(db.result(id,result.strategy()),FinancialRanking.Result.class);
            }
        }
        return result;
    }
}
