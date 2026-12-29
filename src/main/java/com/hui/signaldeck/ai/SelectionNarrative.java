package com.hui.signaldeck.ai;

import com.hui.signaldeck.service.impl.IndustrySelection.Detail;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** 只提供已按展示精度处理的事实。数值与单位一起核验，避免把百分比误作价格。 */
record SelectionNarrative(Map<String,String> facts) {
    private static final Pattern FORBIDDEN = Pattern.compile(
            "买入|卖出|加仓|减仓|建仓|清仓|仓位|抄底|追涨|做多|做空|止盈|止损|买进|卖掉|介入|收益|必涨|必跌|评分|排名|打分|资金流|涨停|保证|推荐|稳赚|目标价");
    static SelectionNarrative from(Detail detail) {
        var m = detail.stock().score().metrics();
        Map<String,String> facts = new LinkedHashMap<>();
        facts.put("标的",detail.stock().code());
        facts.put("截止",detail.date());
        facts.put("收盘",number(m.close(),"元"));
        facts.put("MA20",number(m.ma20(),"元"));
        facts.put("MA60",number(m.ma60(),"元"));
        facts.put("5日前MA20",number(m.previousMa20(),"元"));
        facts.put("近20日涨跌幅",number(m.return20(),"%"));
        facts.put("行业同期涨跌幅",number(detail.benchmark(),"%"));
        facts.put("相对行业",number(m.relative20(),"个百分点"));
        facts.put("近10日上涨日成交额占比（平盘折半）",number(m.risingShare()*100,"%"));
        facts.put("近20日成交额中位数",number(m.medianYi(),"亿元"));
        facts.put("近20日最大回撤",number(m.drawdown(),"%"));
        facts.put("收盘相对MA20偏离",number(m.deviation(),"%"));
        facts.put("当日成交量相对前5日均量",number(m.volumeRatio(),"倍"));
        return new SelectionNarrative(facts);
    }

    static boolean validDate(String date) {
        try {
            return date != null && java.time.LocalDate.parse(date).toString().equals(date);
        } catch (java.time.DateTimeException invalid) {
            return false;
        }
    }

    static boolean valid(com.hui.signaldeck.selection.CombinedSelection.Evidence evidence) {
        try {
            var f = evidence.row().facts();
            var disclosure = java.time.LocalDate.parse(f.disclosure());
            String period = evidence.period();
            if (!period.matches("[0-9]{4}-[1-4]")) return false;
            var end = java.time.YearMonth.of(Integer.parseInt(period.substring(0,4)),
                    Integer.parseInt(period.substring(5)) * 3).atEndOfMonth();
            return evidence.row().code().equals(evidence.detail().stock().code())
                    && disclosure.isAfter(end) && disclosure.isBefore(java.time.LocalDate.parse(evidence.detail().date()));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    static SelectionNarrative from(com.hui.signaldeck.selection.CombinedSelection.Evidence evidence) {
        var narrative = from(evidence.detail());
        var map = narrative.facts();
        var f = evidence.row().facts();
        map.put("财报期",evidence.period());
        map.put("营收同比",f.revenue() == null ? "不可比" : number(f.revenue(),"%"));
        map.put("归母净利润同比",f.profit() == null ? "不可比" : number(f.profit(),"%"));
        map.put("扣非加权净资产回报率",number(f.roe(),"%"));
        map.put("经营现金流净额与净利润之比",f.cashRatio() == null ? "不可比" : number(f.cashRatio(),"倍"));
        map.put("资产负债率",number(f.debt(),"%"));
        map.put("披露日",f.disclosure());
        var labels = Map.of("revenue","营收同比","profit","归母净利润同比","roe","扣非加权净资产回报率",
                "cash","经营现金流净额与净利润之比","debt","资产负债率");
        labels.forEach((key,label) -> {
            var median = evidence.medians().get(key);
            if (median != null) map.put(label+"行业中位数", number(median, key.equals("cash") ? "倍" : "%"));
        });
        if (!f.notes().isEmpty()) map.put("财报限制","部分指标存在可比性限制");
        return narrative;
    }

    private static String number(double value,String unit) {
        if (!Double.isFinite(value)) return "不可比";
        return String.format(Locale.ROOT,"%.2f",value) + unit;
    }

    static String clean(String text) {
        return text == null ? "" : text.replace("**","").replaceAll("[\\r\\n]+","\n").strip();
    }

    String rejection(String text, AnalysisPolicy policy) {
        // 综合解读还要覆盖经营数据和披露滞后。保留上限，整段验证后再展示。
        int limit = facts.containsKey("财报期") ? 900 : 480;
        if (text.length() > limit) return "too_long";
        if (text.length() < 15 || !text.matches("(?s).*\\p{IsHan}.*")) return "length_or_language";
        String compact = Normalizer.normalize(text,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Cf}]+","").replace('−','-');
        String checked = facts.containsKey("财报期") ? compact.replace("净资产收益率","净资产回报率") : compact;
        if (policy.blocked(compact) || FORBIDDEN.matcher(checked.replaceAll("[^\\p{IsHan}]","")).find()) return "content";
        String body = compact.replaceAll("(?i)MA(?:20|60)(?!\\d)","均线");
        if (facts.containsKey("财报期")) body = body.replaceAll("(?i)ROE","净资产回报率");
        if (compact.matches(".*[<>\\[\\]{}].*") || body.matches(".*[a-zA-Z].*"))
            return "unexpected_format";
        if (facts.containsKey("财报期") && !compact.matches(".*(营收|利润|负债|现金流|净资产|扣非).*"))
            return "missing_finance";
        if (!FactCheck.selection(compact, facts)) return "unverified_fact";
        return policy.permits(ContentReviewer.Stage.SELECTION_REPORT,text) ? null : "content";
    }
}
