package com.hui.signaldeck.selection;

import com.hui.signaldeck.service.impl.IndustrySelection.*;
import java.util.*;
import java.util.function.Function;

/** 只对同一技术批次做对照实验，不覆盖线上技术排名。 */
public final class FinancialRanking {
    public static final String VERSION = "V2-finance-pilot";
    public record Parts(double revenue, double profit, double roe, double cash, double debt) {
        public double sum() { return revenue + profit + roe + cash + debt; }
    }
    public record Row(String code, String name, int oldRank, double technical, boolean oldPick,
                      FinancialFacts facts, Parts parts, double total, boolean filtered) {}
    public record Result(String runId, String board, String day, String period, String strategy,
                         String mode, int complete, int scored, Map<String,String> pending,
                         List<Row> ranking, List<String> candidates) {}

    public static boolean technicalOnly(String name) {
        return name.matches(".*(银行|证券|保险|金融|券商).*");
    }

    // 百分位按小于该值的个数与同值平均位置计算。不可比项不参与分布，也不给该项加分。
    private static double points(Collection<FinancialFacts> peers, FinancialFacts f,
                                 Function<FinancialFacts,Double> field, double weight) {
        Double value = field.apply(f);
        if (value == null) return 0;
        int count = 0, below = 0, same = 0;
        for (var peer : peers) {
            Double x = field.apply(peer);
            if (x == null) continue;
            count++;
            if (x < value) below++;
            else if (x.doubleValue() == value.doubleValue()) same++;
        }
        return count < 2 ? 0 : weight * (below + (same-1)*.5) / (count-1);
    }

    public static Result compare(Report report, String period, List<Pick> all,
                                 Map<String,FinancialFacts> facts, Map<String,String> pending) {
        if (all.size() != report.scored()) throw new IllegalStateException("技术样本数量不一致");
        boolean finance = technicalOnly(report.name());
        boolean use = !finance && facts.size() >= 10 && facts.size()*10 >= all.size()*9;
        var old = report.candidates().stream().map(Pick::code).toList();
        var rows = new ArrayList<Row>();
        var peers = facts.values();
        for (var p : all) {
            var f = facts.get(p.code());
            if (use && f == null) continue;
            Parts parts = null;
            double score = p.score().raw();
            if (use) {
                parts = new Parts(points(peers,f,FinancialFacts::revenue,.4),
                        points(peers,f,FinancialFacts::profit,.5), points(peers,f,FinancialFacts::roe,.7),
                        points(peers,f,FinancialFacts::cashRatio,.6), points(peers,f,x -> -x.debt(),.3));
                score = score * .75 + parts.sum();
            }
            rows.add(new Row(p.code(),p.name(),p.rank(),p.score().raw(),old.contains(p.code()),
                    f,parts,score,!p.score().exclusions().isEmpty()));
        }
        // 原始名次已包含技术分、回撤及代码的稳定排序。风险过滤先于候选截断。
        rows.sort(Comparator.comparingDouble(Row::total).reversed().thenComparingInt(Row::oldRank));
        var candidates = use ? rows.stream().filter(r -> !r.filtered() && r.total() >= 7)
                .limit(5).map(Row::code).toList() : old;
        return new Result(report.runId(),report.name(),report.date(),period,VERSION,
                use ? "COMBINED" : finance ? "FINANCIAL_SECTOR" : "LOW_COVERAGE",
                facts.size(),all.size(),pending,rows,candidates);
    }
}
