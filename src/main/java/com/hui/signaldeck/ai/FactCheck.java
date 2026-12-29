package com.hui.signaldeck.ai;

import com.hui.signaldeck.model.vo.market.MarketViews.Bar;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** 只解释有限的“指标 + 数值 + 单位”语法。不能用报告中碰巧相等的另一个数字作证。 */
final class FactCheck {
    enum Rejection { UNSOURCED, DATE_MISMATCH, AMBIGUOUS_NUMBER, VALUE_OR_UNIT, SIGNAL, UNBOUND_NUMBER }
    private static final Pattern SEPARATED = Pattern.compile("(MA(?:5|10|20|60)|RSI14)\\s+(?=[+-]?\\d)");
    private static final Pattern PERIOD = Pattern.compile("日线|周线|月线");
    private static final Pattern VALUE = Pattern.compile(
            "(?:为|是|约为|约|报|达|:|=|在)?\\(?(增长|上涨|下降|减少|下滑|下跌|降低|涨|跌)?"
            + "([+-]?\\d{1,18}(?:\\.\\d{1,10})?)(个百分点|亿元|万元|亿股|万股|股|元|%|倍|根|分|名|成|日|期|天)?");
    private static final Pattern UNBOUND = Pattern.compile(
            "[\\p{N}%]|百分点|百分之|[零〇一二两三四五六七八九十百千万亿]+(?:点|元|股|成|倍|%)");
    private static final Pattern STORED = Pattern.compile("(-?\\d+(?:\\.\\d+)?)(元|亿元|%|个百分点|倍)");
    private static final Pattern DATE = Pattern.compile("(?<![\\d.])\\d{4}-\\d{2}-\\d{2}(?!\\d)");
    private static final Pattern UNSOURCED = Pattern.compile("未复权|不复权|后复权|实时价|快照|盘中价|主力资金|资金流入|资金流出|北向资金|据公告|据新闻");
    private static final Map<String,String> ALIASES = Map.ofEntries(
            Map.entry("收","收盘"), Map.entry("开","开盘"), Map.entry("高","最高价"),Map.entry("低","最低价"),
            Map.entry("成交量股","成交量"), Map.entry("成交额元","成交额"),
            Map.entry("成交量相对前5期均量倍数","成交量相对前5期均量"),
            Map.entry("近20日最大回撤","最大回撤"), Map.entry("相对行业","领先行业"),
            Map.entry("扣非加权净资产回报率","扣非加权ROE"));
    private final Map<String,BigDecimal> values = new HashMap<>();
    private final Map<String,String> units = new HashMap<>();
    private final Map<String,String> dates = new HashMap<>();
    private final Map<String,BigDecimal> previous = new HashMap<>();

    static String technicalUnit(String label) {
        if (label.matches("开|高|低|收|MA(5|10|20|60)|BOLL[上下]轨|近(20|60)期最[高低]")) return "元";
        if (label.matches("近(5|10|20|60)期涨跌幅%")) return "%";
        return switch (label) {
            case "有效根数" -> "根";
            case "成交量股" -> "股";
            case "成交额元" -> "元";
            case "成交量相对前5期均量倍数" -> "倍";
            case "DIF","DEA","MACD柱","K","D","J","RSI14" -> "";
            default -> null;
        };
    }

    private void add(String label, BigDecimal value, String unit) {
        values.put(label,value);
        units.put(label,unit);
        String alias = ALIASES.get(label);
        if (alias != null) {
            values.put(alias,value);
            units.put(alias,unit);
        }
    }

    static boolean selection(String text, Map<String,String> facts) {
        var check = new FactCheck();
        facts.forEach((key,value) -> {
            var m = STORED.matcher(value);
            if (m.matches()) check.add(key,new BigDecimal(m.group(1)),m.group(2));
        });
        return !PERIOD.matcher(text).find() && check.verify(text,true) == null;
    }

    static Map<String,FactCheck> periods(Map<String,Object> model, TechnicalFacts.Report report) {
        var result = new HashMap<String,FactCheck>();
        for (var period : List.of("日线","周线","月线")) {
            if (!(model.get(period) instanceof Map<?,?> metrics)) continue;
            FactCheck check = new FactCheck();
            metrics.forEach((key,value) -> {
                String name = key.toString();
                if (value instanceof Number n)
                    check.add(name.replace("%",""), new BigDecimal(n.toString()), technicalUnit(name));
                if (value instanceof String date) check.dates.put(name,date);
            });
            // 用同一批、同一预热起点的 K 线去掉末根重算，避免用当前相对位置推断穿越。
            var candles = report.charts().getOrDefault(period,List.of());
            if (candles.size() >= 3) {
                var prior = candles.subList(0,candles.size()-1).stream()
                        .map(c -> new Bar(0,c.open(),c.high(),c.low(),c.close(),c.volume(),null,false)).toList();
                TechnicalFacts.calculate(prior).metrics().forEach((key,value) -> {
                    if (value instanceof Number n) check.previous.put(key,new BigDecimal(n.toString()));
                });
            }
            result.put(period,check);
        }
        return result;
    }

    /** 降级摘要只用当前报告的已完成 K 线，绝不拼接模型文字或混用快照。 */
    static String summary(Map<String,FactCheck> periods) {
        var lines = new StringJoiner("；","系统摘要（前复权） · ","。");
        for (String name : List.of("日线","周线","月线")) {
            var period = periods.get(name);
            if (period == null || !period.dates.containsKey("截至")) continue;
            var close = period.values.get("收");
            if (close == null) continue;
            String line = name + " " + period.dates.get("截至") + " 收盘 " + close + " 元";
            var mean = period.values.get("MA20");
            if (mean != null) {
                String position = switch (close.compareTo(mean)) {
                    case 1 -> "高于";
                    case -1 -> "低于";
                    default -> "等于";
                };
                line += "，" + position + " MA20（" + mean + " 元）";
            }
            lines.add(line);
        }
        return lines.setEmptyValue("请参照已加载的行情图表。").toString();
    }

    static boolean technical(String body, Map<String,FactCheck> periods) {
        return rejection(body,periods) == null;
    }

    static Rejection rejection(String body, Map<String,FactCheck> periods) {
        // MA5 43.79 中的空格分隔指标和读数。不能先删除空白，也不能猜测 MA543.79 的断点。
        String normalized = Normalizer.normalize(body,Normalizer.Form.NFKC).replace('−','-');
        // 按周期切分前，将紧邻周期的条件词留在同一分句，数值仍按该周期逐个核对。
        String text = SEPARATED.matcher(normalized).replaceAll("$1=").replaceAll("\\s+","")
                .replaceAll("(如果|一旦|假如|倘若|若)(日线|周线|月线)","$2$1");
        if (text.matches(".*(营收|净利润|财报|负债率|市盈率|市净率|估值水平|除权价|资金净额|后复权).*"))
            return Rejection.UNSOURCED;
        var matcher = PERIOD.matcher(text);
        int start = 0;
        var current = new FactCheck();
        while (matcher.find()) {
            var reason = current.verify(text.substring(start,matcher.start()),false);
            if (reason != null) return reason;
            current = periods.getOrDefault(matcher.group(),new FactCheck());
            start = matcher.end();
        }
        return current.verify(text.substring(start),false);
    }

    private Rejection verify(String text, boolean selection) {
        if (text.isEmpty()) return null;
        if (UNSOURCED.matcher(text).find()) return Rejection.UNSOURCED;
        text = text.replace("收盘价","收盘").replace("开盘价","开盘")
                .replace("净资产收益率","净资产回报率").replace("MACD柱值","MACD柱");
        if (!selection) text = text.replaceAll("近(5|10|20|60)期(?=上涨|下跌|涨(?!跌)|跌)","近$1期涨跌幅")
                .replaceAll("(近(?:20|60)期最[高低])(?:价|点)","$1")
                .replaceAll("成交量(?:为|是|相对|相当于)前5期均量的?(?=[+-]?\\d)","成交量相对前5期均量");
        var date = DATE.matcher(text);
        while (date.find()) {
            String prefix = text.substring(0,date.start());
            String key = prefix.matches("(?s).*近20期最高[^,。;]{0,20}") ? "近20期最高日期"
                    : prefix.matches("(?s).*近20期最低[^,。;]{0,20}") ? "近20期最低日期" : "截至";
            if (!date.group().equals(dates.get(key))) return Rejection.DATE_MISMATCH;
        }
        text = date.replaceAll("");
        var keys = values.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
        var clean = new StringBuilder();
        for (int i = 0; i < text.length();) {
            String key = null;
            for (String k : keys) {
                if (text.startsWith(k,i)) { key = k; break; }
            }
            if (key == null) {
                clean.append(text.charAt(i++));
                continue;
            }
            i += key.length();
            clean.append(key);
            var m = VALUE.matcher(text).region(i,text.length());
            if (m.lookingAt()) {
                if (Character.isDigit(key.charAt(key.length()-1)) && Character.isDigit(text.charAt(i)))
                    return Rejection.AMBIGUOUS_NUMBER;
                if (!matches(key,m.group(1),m.group(2),Objects.toString(m.group(3),""))) return Rejection.VALUE_OR_UNIT;
                i = m.end();
            }
        }
        String claims = clean.toString();
        if (!SignalClaims.valid(claims,values,previous,selection)) return Rejection.SIGNAL;
        // 只消除真实存在的指标名中的周期数字，禁止给缺失指标编造读数。
        for (String key : keys) if (key.matches(".*[0-9].*")) claims = claims.replace(key,"");
        return UNBOUND.matcher(claims.replace("前5期均量","").replace("KDJ","")).find() ? Rejection.UNBOUND_NUMBER : null;
    }

    private boolean matches(String key, String direction, String number, String unit) {
        BigDecimal actual = new BigDecimal(number);
        if (direction != null) {
            if (!Character.isDigit(number.charAt(0)) || actual.signum() == 0) return false;
            if (!direction.matches("增长|上涨|涨")) actual = actual.negate();
        }
        BigDecimal expected = values.get(key);
        if (key.equals("领先行业") && expected.signum() <= 0) return false;
        String required = units.get(key);
        if (unit.isEmpty() && required.equals("元") && !key.startsWith("成交额")) unit = "元";
        if (Set.of("股","元").contains(required) && unit.endsWith(required) && unit.length() == 2) {
            expected = expected.movePointLeft(unit.startsWith("万") ? 4 : 8);
            unit = required;
        }
        if (!required.equals(unit)) return false;
        return actual.compareTo(expected) == 0 || (actual.scale() >= 2
                && actual.compareTo(expected.setScale(actual.scale(),RoundingMode.HALF_UP)) == 0);
    }
}
