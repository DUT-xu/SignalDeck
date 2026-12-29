package com.hui.signaldeck.ai;

import java.math.BigDecimal;
import java.util.Map;
import java.util.regex.Pattern;

/** 有限断言核对。条件句仍由 FactCheck 检查所有数字，不将假设当作已发生信号。 */
final class SignalClaims {
    private static final String METRIC = "收盘|MA(?:5|10|20|60)|DIF|DEA|BOLL上轨|BOLL下轨";
    private static final String AVERAGE = "MA(?:5|10|20|60)";
    private static final Pattern COMPARE = comparison(METRIC);
    private static final Pattern TECHNICAL_COMPARE = comparison(AVERAGE+"(?:(?:、|和|及|与)"+AVERAGE+")+|"+METRIC);
    private static Pattern comparison(String right) {
        return Pattern.compile("("+METRIC+")?(?:已|目前|仍|位)?"
                + "(高于|低于|站上|上穿|下穿|跌破|突破|位于)("+right+")(上方|下方)?");
    }
    private static final Pattern FINANCE = Pattern.compile(
            "(营收|营业收入|归母净利润|净利润|利润|扣非加权ROE|扣非加权净资产回报率|资产负债率|经营现金流净额与净利润之比)"
            + "(?:同比)?(?:增速|增幅)?(?:明显|有所|出现)?(增长|上升|增加|下降|减少|下滑|降低|为负|为正|高于|低于|优于|弱于)(行业中位数|同行中位数)?");
    private static final Pattern CASH = Pattern.compile("(?:经营)?现金流(?:净额)?(低于|高于|不足以覆盖|覆盖|未覆盖)(?:同期)?净利润");
    private static final Pattern CROSS = Pattern.compile("(?:MACD|DIF)(?:形成|出现|发生)?(金叉|死叉)");
    private static final Pattern SIGN = Pattern.compile("(MACD柱|DIF|DEA)(?:位于|处于|为)?(正|负|零轴上|零轴下)");
    private static final Pattern CONDITIONAL = Pattern.compile("若|如果|一旦|假如|倘若|能否|是否|有待|尚需|需观察|需关注");
    private static final Pattern INVALID = Pattern.compile("已确认突破|连续放量|连续缩量|量价背离已确认|确认背离|创历史新[高低]");
    private static final Pattern EXTREME = Pattern.compile("(突破|跌破|创)(?:了)?近(20|60)期(?:最|新)?(高|低)");

    static boolean valid(String text, Map<String,BigDecimal> current, Map<String,BigDecimal> prior, boolean selection) {
        for (String raw : text.split("[,。;！!?？]")) {
            String clause = raw.replace("(","").replace(")","");
            if (clause.isEmpty()) continue;
            var condition = CONDITIONAL.matcher(clause);
            if (condition.find()) clause = clause.substring(0,condition.start());
            if (clause.isEmpty()) continue;
            if (INVALID.matcher(clause).find() || !financial(clause,current)) return false;
            var comparison = (selection ? COMPARE : TECHNICAL_COMPARE).matcher(clause);
            while (comparison.find()) {
                String left = comparison.group(1);
                String right = comparison.group(3);
                if (left == null && right.equals("DEA")) left = "DIF";
                if (left == null || left.equals("收盘")) left = selection ? "收盘" : "收";
                String action = comparison.group(2);
                if (action.equals("位于") && comparison.group(4) == null) return false;
                boolean up = !action.matches("低于|下穿|跌破") && !"下方".equals(comparison.group(4));
                for (String target : right.split("[、和及与]")) {
                    if (!relation(current,prior,left,target,up,action.matches("上穿|下穿|跌破|突破"))) return false;
                }
            }
            var cross = CROSS.matcher(clause);
            while (cross.find())
                if (!relation(current,prior,"DIF","DEA",cross.group(1).equals("金叉"),true)) return false;
            if (cross.replaceAll("").matches(".*(金叉|死叉).*")) return false;
            var sign = SIGN.matcher(clause);
            while (sign.find()) {
                var value = current.get(sign.group(1));
                if (value == null || value.signum() != (sign.group(2).matches("正|零轴上") ? 1 : -1)) return false;
            }
            var extreme = EXTREME.matcher(clause);
            while (extreme.find()) {
                boolean high = extreme.group(3).equals("高");
                var boundary = prior.get("近"+extreme.group(2)+"期最"+extreme.group(3));
                var price = current.get(extreme.group(1).equals("创") ? extreme.group(3) : "收");
                if (price == null || boundary == null || price.compareTo(boundary) != (high ? 1 : -1)) return false;
            }
            if (clause.contains("多头排列") || clause.contains("空头排列")) {
                boolean up = clause.contains("多头排列");
                if (!relation(current,prior,"MA5","MA10",up,false)
                        || !relation(current,prior,"MA10","MA20",up,false)) return false;
            }
            if (clause.matches(".*RSI(?:14)?.*(?:超买|超卖).*")) {
                var rsi = current.get("RSI14");
                if (rsi == null || (clause.contains("超买") ? rsi.doubleValue() < 70 : rsi.doubleValue() > 30)) return false;
            }
            if (selection && clause.matches(".*(?:中期均线|MA20)(?:持续|继续|正在)?(?:上行|下行|上移|下移|走高|走低).*")) {
                boolean up = clause.matches(".*(上行|上移|走高).*");
                if (!relation(current,prior,"MA20","5日前MA20",up,false)) return false;
            }
            if (selection && clause.matches(".*(?:领先|跑赢|落后|跑输)行业.*")) {
                var relative = current.get("相对行业");
                boolean ahead = clause.contains("领先行业") || clause.contains("跑赢行业");
                if (relative == null || relative.signum() != (ahead ? 1 : -1)) return false;
            }
            if (clause.matches(".*(放量|缩量|量能放大|量能萎缩).*")) {
                var ratio = current.get(selection ? "当日成交量相对前5日均量" : "成交量相对前5期均量倍数");
                boolean more = clause.contains("放量") || clause.contains("量能放大");
                if (ratio == null || ratio.compareTo(BigDecimal.ONE) != (more ? 1 : -1)) return false;
            }
        }
        return true;
    }

    private static boolean relation(Map<String,BigDecimal> now, Map<String,BigDecimal> prior,
                                    String a, String b, boolean up, boolean crossing) {
        int direction = up ? 1 : -1;
        if (now.get(a) == null || now.get(b) == null || now.get(a).compareTo(now.get(b)) != direction) return false;
        return !crossing || (prior.get(a) != null && prior.get(b) != null
                && prior.get(a).compareTo(prior.get(b)) != direction);
    }

    private static boolean financial(String clause, Map<String,BigDecimal> values) {
        var cash = CASH.matcher(clause);
        while (cash.find()) {
            var ratio = values.get("经营现金流净额与净利润之比");
            if (ratio == null) return false;
            int cmp = ratio.compareTo(BigDecimal.ONE);
            if (cash.group(1).equals("覆盖") ? cmp < 0 : cmp != (cash.group(1).equals("高于") ? 1 : -1)) return false;
        }
        var m = FINANCE.matcher(clause);
        while (m.find()) {
            String key = switch (m.group(1)) {
                case "营收","营业收入" -> "营收同比";
                case "利润","净利润","归母净利润" -> "归母净利润同比";
                case "扣非加权ROE" -> "扣非加权净资产回报率";
                default -> m.group(1);
            };
            String action = m.group(2);
            boolean comparison = action.matches("高于|低于|优于|弱于");
            if (comparison && m.group(3) == null) return false;
            if (!comparison && !key.endsWith("同比") && !action.startsWith("为")) return false;
            var value = values.get(key);
            var ref = comparison ? values.get(key+"行业中位数") : BigDecimal.ZERO;
            boolean up = action.matches("增长|上升|增加|为正|高于|优于");
            if (value == null || ref == null || value.compareTo(ref) != (up ? 1 : -1)) return false;
        }
        return true;
    }
    private SignalClaims() {}
}
