package com.hui.signaldeck.selection;

import com.hui.signaldeck.integration.fuyao.FuyaoData.Candle;
import com.hui.signaldeck.service.impl.IndustrySelection;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** 时间按上海交易日，收益、超额、回撤均以百分数记录；正回撤表示从峰值损失的幅度。 */
public final class StrategyValidation {
    private StrategyValidation() {}
    public static final List<Integer> WINDOWS = List.of(1,5,10,20,60);
    public static final String INDEX = "000300.SH";
    public record Stock(String code,String name,double technical,Double combined,boolean v1,boolean v2) {}
    public record Batch(String id,String board,String name,LocalDate day,String technicalVersion,
                        String combinedVersion,String period,String mode,List<Stock> stocks) {}
    public record Outcome(LocalDate entry,LocalDate exit,double open,double close,double gain,
                          double industryExcess,double indexExcess,double drawdown) {}
    public record Window(LocalDate checkedDay,Map<String,Outcome> results,Map<String,String> pending) {}

    public static Batch freeze(IndustrySelection.Report report,List<IndustrySelection.Pick> all,FinancialRanking.Result result) {
        if (result != null && !result.runId().equals(report.runId())) throw new IllegalArgumentException("批次不匹配");
        var old = report.candidates().stream().map(IndustrySelection.Pick::code).toList();
        var scores = new HashMap<String,Double>();
        boolean comparable = result != null && "COMBINED".equals(result.mode());
        if (comparable) result.ranking().forEach(row -> scores.put(row.code(),row.total()));
        var stocks = all.stream().map(p -> new Stock(p.code(),p.name(),p.score().raw(),scores.get(p.code()),
                old.contains(p.code()),comparable && result.candidates().contains(p.code()))).toList();
        return new Batch(report.runId(),report.board(),report.name(),LocalDate.parse(report.date()),report.strategy(),
                comparable ? result.strategy() : null,result == null ? null : result.period(),
                result == null ? "UNAVAILABLE" : result.mode(),stocks);
    }

    private static boolean valid(BigDecimal value) {
        return value != null && value.signum()>0 && Double.isFinite(value.doubleValue());
    }
    private static Double benchmark(Map<LocalDate,Candle> series,LocalDate start,LocalDate end) {
        var first = series.get(start);
        var last = series.get(end);
        if (first == null || last == null || !valid(first.open_price()) || !valid(last.close_price())) return null;
        return (last.close_price().doubleValue()/first.open_price().doubleValue()-1)*100;
    }

    /** 仅明确零成交量才顺延入场。缺行无法区分停牌和数据故障，不能跳过或按零收益填补。 */
    public static Window measure(Batch batch,List<LocalDate> sessions,int h,
                                 Map<String,Map<LocalDate,Candle>> prices,Window previous) {
        if (!WINDOWS.contains(h) || sessions.size()<h || !sessions.get(0).isAfter(batch.day()))
            throw new IllegalArgumentException("观察窗口无效");
        var results = new TreeMap<String,Outcome>();
        if (previous != null) results.putAll(previous.results());
        var pending = new TreeMap<String,String>();
        for (var stock : batch.stocks()) {
            String code = stock.code();
            if (results.containsKey(code)) continue;
            var series = prices.getOrDefault(code,Map.of());
            int start = 0;
            while (start < sessions.size()) {
                var c = series.get(sessions.get(start));
                if (c == null || c.volume() == null || c.volume().signum()!=0) break;
                start++;
            }
            if (start+h > sessions.size()) { pending.put(code,"WAIT_ENTRY_OR_EXIT"); continue; }
            LocalDate entry = sessions.get(start), exit = sessions.get(start+h-1);
            var first = series.get(entry);
            if (first == null || !valid(first.open_price())) { pending.put(code,"ENTRY_GAP"); continue; }
            double open = first.open_price().doubleValue(), peak = open, drawdown = 0, close = 0;
            for (int i=start;i<start+h;i++) {
                var c = series.get(sessions.get(i));
                if (c == null || !valid(c.close_price()) || !valid(c.volume())) {
                    pending.put(code,"PRICE_GAP");
                    break;
                }
                close = c.close_price().doubleValue();
                peak = Math.max(peak,close);
                drawdown = Math.max(drawdown,(1-close/peak)*100);
            }
            if (pending.containsKey(code)) continue;
            var sector = benchmark(prices.getOrDefault(batch.board(),Map.of()),entry,exit);
            var index = benchmark(prices.getOrDefault(INDEX,Map.of()),entry,exit);
            if (sector == null || index == null) { pending.put(code,"BENCHMARK_GAP"); continue; }
            double gain = (close/open-1)*100;
            results.put(code,new Outcome(entry,exit,open,close,gain,gain-sector,gain-index,drawdown));
        }
        return new Window(sessions.get(sessions.size()-1),results,pending);
    }

    /** 先保存分子和分母，跨日合并后再计算均值，防止各日候选数不同导致平均数失真。 */
    public record Totals(int count,double gain,double industry,double index,double drawdown,
                         int positive,int beatIndustry,int beatIndex) {
        static Totals of(Outcome o) {
            return new Totals(1,o.gain(),o.industryExcess(),o.indexExcess(),o.drawdown(),
                    o.gain()>0?1:0,o.industryExcess()>0?1:0,o.indexExcess()>0?1:0);
        }
        Totals plus(Totals t) {
            return new Totals(count+t.count,gain+t.gain,industry+t.industry,index+t.index,drawdown+t.drawdown,
                    positive+t.positive,beatIndustry+t.beatIndustry,beatIndex+t.beatIndex);
        }
        Metrics mean() {
            return new Metrics(count,gain/count,industry/count,index/count,drawdown/count,
                    positive*100.0/count,beatIndustry*100.0/count,beatIndex*100.0/count);
        }
    }
    public record Metrics(int samples,double meanReturn,double meanIndustryExcess,double meanIndexExcess,
                          double meanDrawdown,double positiveRate,double beatIndustryRate,double beatIndexRate) {}
    public record DayStats(String board,LocalDate day,String mode,int samples,int missing,int v1Count,int v2Count,
                           boolean paired,Map<String,Totals> totals,LocalDate lastExit) {
        public DayStats(String board,LocalDate day,String mode,int samples,int missing,int v1Count,int v2Count,
                        boolean paired,Map<String,Totals> totals) {
            this(board,day,mode,samples,missing,v1Count,v2Count,paired,totals,null);
        }
    }
    public record Comparison(int batches,int pairedBatches,int samples,int missing,Map<String,Metrics> groups,
                             Metrics pairedV1,Metrics pairedV2,
                             Double pairedReturnDelta,Double pairedDrawdownDelta) {}

    private static Metrics pairedMean(List<Metrics> list) {
        if (list.isEmpty()) return null;
        var n = list.size();
        return new Metrics(list.stream().mapToInt(Metrics::samples).sum(),
                list.stream().mapToDouble(Metrics::meanReturn).sum()/n,
                list.stream().mapToDouble(Metrics::meanIndustryExcess).sum()/n,
                list.stream().mapToDouble(Metrics::meanIndexExcess).sum()/n,
                list.stream().mapToDouble(Metrics::meanDrawdown).sum()/n,
                list.stream().mapToDouble(Metrics::positiveRate).sum()/n,
                list.stream().mapToDouble(Metrics::beatIndustryRate).sum()/n,
                list.stream().mapToDouble(Metrics::beatIndexRate).sum()/n);
    }

    private static String band(double score) {
        int lower = Math.min(9,(int)score);
        return lower<5 ? "below5" : lower+"-"+(lower+1);
    }

    public static DayStats stats(Batch b,Window w) {
        var totals = new TreeMap<String,Totals>();
        int old = 0, mixed = 0;
        boolean ready = true;
        LocalDate lastExit = null;
        for (var s : b.stocks()) {
            if (s.v1()) old++;
            if (s.v2()) mixed++;
            var outcome = w.results().get(s.code());
            if (outcome == null) {
                if (s.v1() || s.v2()) ready = false;
                continue;
            }
            // 以两榜所有候选中最晚退出日为下一笔模拟的起点，兼顾停牌导致的顺延。
            if ((s.v1() || s.v2()) && (lastExit == null || outcome.exit().isAfter(lastExit))) lastExit = outcome.exit();
            var t = Totals.of(outcome);
            totals.merge("v1/"+band(s.technical()),t,Totals::plus);
            if (s.combined()!=null) totals.merge("v2/"+band(s.combined()),t,Totals::plus);
            if (s.v1()) totals.merge("v1",t,Totals::plus);
            if (s.v2()) totals.merge("v2",t,Totals::plus);
            if (s.v1()!=s.v2() && "COMBINED".equals(b.mode()))
                totals.merge(s.v1()?"onlyV1":"onlyV2",t,Totals::plus);
        }
        return new DayStats(b.board(),b.day(),b.mode(),b.stocks().size(),w.pending().size(),old,mixed,
                ready && old>0 && mixed>0,totals,lastExit);
    }

    // 双榜均有候选且候选行情完整时才配对。每个行业交易日等权，避免候选多的一方占更大权重。
    public static Comparison compare(List<DayStats> days) {
        int samples=0, missing=0;
        var old = new ArrayList<Metrics>();
        var mixed = new ArrayList<Metrics>();
        var totals = new TreeMap<String,Totals>();
        for (var day : days) {
            samples += day.samples();
            missing += day.missing();
            day.totals().forEach((key,t) -> {
                if (!key.startsWith("only") || day.paired()) totals.merge(key,t,Totals::plus);
            });
            if (!day.paired()) continue;
            old.add(day.totals().get("v1").mean());
            mixed.add(day.totals().get("v2").mean());
        }
        var groups = new TreeMap<String,Metrics>();
        totals.forEach((key,t) -> groups.put(key,t.mean()));
        var a = pairedMean(old);
        var b = pairedMean(mixed);
        return new Comparison(days.size(),old.size(),samples,missing,groups,a,b,
                a==null?null:b.meanReturn()-a.meanReturn(),a==null?null:b.meanDrawdown()-a.meanDrawdown());
    }
}
