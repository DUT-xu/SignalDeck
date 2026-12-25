package com.hui.signaldeck.ai;

import com.hui.signaldeck.service.impl.IndustrySelection.Detail;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** 只提供已按展示精度处理的事实。数值与单位一起核验，避免把百分比误作价格。 */
record SelectionNarrative(Map<String,String> facts) {
    private static final Pattern NUMBER = Pattern.compile("([+-]?\\d+(?:\\.\\d+)?)(个百分点|亿元|元|%|倍|日|期|天|分|名|成)?");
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
        if (!f.notes().isEmpty()) map.put("财报限制",String.join("、",f.notes()));
        return narrative;
    }

    private static String number(double value,String unit) {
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
        Set<String> allowed = new HashSet<>();
        for (var entry : facts.entrySet()) {
            if (Set.of("标的","截止","财报期").contains(entry.getKey())) continue;
            String value = entry.getValue();
            allowed.add(value);
            if (value.endsWith("元") && !value.endsWith("亿元")) allowed.add(value.substring(0,value.length()-1));
        }
        if (facts.containsKey("财报期") && !compact.matches(".*(营收|利润|负债|现金流|净资产|扣非).*"))
            return "missing_finance";
        var matcher = NUMBER.matcher(body);
        while (matcher.find()) {
            String token = matcher.group().replaceFirst("^\\+","");
            if (token.matches("(5|10|20|60)(日|期|天)")) continue;
            // 允许模型去掉小数末尾的零，禁止自行添加未提供的目标价或阈值。
            var numeric = new java.math.BigDecimal(matcher.group(1)).stripTrailingZeros();
            // “同比下降5.28%”与“-5.28%”同义，仅限明确下降且未写正负号的百分数。
            if ("%".equals(matcher.group(2)) && Character.isDigit(token.charAt(0))
                    && !matcher.group(1).startsWith("+")
                    && body.substring(0,matcher.start()).matches(".*(下降|减少|下滑|下跌|降低|降幅为|跌幅为)$"))
                numeric = numeric.negate();
            if (numeric.scale() > 2) return "unverified_number";
            String canonical = numeric.setScale(2).toPlainString() + Objects.toString(matcher.group(2),"");
            if (!allowed.contains(canonical)) return "unverified_number";
        }
        return null;
    }
}
