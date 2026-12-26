package com.hui.signaldeck.selection;

import tools.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

/** 同期累计合并口径。增长率、ROE、负债率单位为百分点，现金含量为倍数。 */
public record FinancialFacts(String disclosure, Double revenue, Double profit, double roe,
                             Double cashRatio, double debt, List<String> notes) {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    // 在集中披露窗口结束后统一换期，避免先披露的公司获得不同的比较基准。
    public static LocalDate commonEnd(LocalDate date) {
        int y = date.getYear();
        return switch (date.getMonthValue()) {
            case 1,2,3,4 -> LocalDate.of(y-1,9,30);
            case 5,6,7,8 -> LocalDate.of(y,3,31);
            case 9,10 -> LocalDate.of(y,6,30);
            default -> LocalDate.of(y,9,30);
        };
    }

    public static String period(LocalDate end) {
        return end.getYear() + "-" + end.getMonthValue()/3;
    }

    private static LocalDate date(JsonNode row, String key) {
        return Instant.ofEpochMilli(row.path(key).asLong(0)).atZone(ZONE).toLocalDate();
    }

    private static JsonNode row(JsonNode data, String code, LocalDate end, LocalDate day) {
        for (var item : data.path("item")) {
            if (!code.equals(item.path("thscode").asString("")) || !date(item,"period_end_ms").equals(end)) continue;
            LocalDate disclosed = date(item,"report_date_ms");
            if (disclosed.isAfter(end) && disclosed.isBefore(day)) return item;
        }
        throw new IllegalArgumentException("报表缺失或尚未披露");
    }

    private static double number(JsonNode node) {
        if (node == null) throw new IllegalArgumentException("财务字段缺失");
        try {
            double value = Double.parseDouble(node.asString("").strip().replaceFirst("%$", ""));
            if (Double.isFinite(value)) return value;
        } catch (NumberFormatException ignored) {
            // 上游空串及占位符不能解释为零。
        }
        throw new IllegalArgumentException("财务字段缺失");
    }

    private static double growth(Map<String,JsonNode> metrics, String key, double now, double base) {
        var value = metrics.getOrDefault("calculate_" + key, metrics.get(key));
        if (value != null && !value.isNull() && !value.asString("").isBlank()) return number(value);
        return (now / base - 1) * 100;
    }

    public static FinancialFacts parse(JsonNode raw, String code, LocalDate end, LocalDate day) {
        var income = row(raw.path("income"),code,end,day);
        var prior = row(raw.path("income"),code,end.minusYears(1),day);
        var cash = row(raw.path("cash"),code,end,day);
        var indicators = raw.path("indicators");
        if (!code.equals(indicators.path("thscode").asString("")) ||
                !period(end).equals(indicators.path("report").asString("")))
            throw new IllegalArgumentException("指标报告期或代码不符");
        Map<String,JsonNode> fields = new HashMap<>();
        for (var group : indicators.path("abilities"))
            for (var field : group.path("indicators"))
                fields.put(field.path("index_id").asString(""),field.path("value"));

        double sales = number(income.path("operating_income"));
        double base = number(prior.path("operating_income"));
        double parent = number(income.path("parent_holder_net_profit"));
        double last = number(prior.path("parent_holder_net_profit"));
        double net = number(income.path("net_profit"));
        double flow = number(cash.path("act_cash_flow_net"));
        var notes = new ArrayList<String>();
        if (base <= 0) notes.add("营收基数非正");
        if (last <= 0) notes.add(parent > 0 ? "扭亏或零基数转正" : "归母基数非正");
        else if (parent < 0) notes.add("转亏");
        // 净利率不足千分之一时，极小分母会放大现金含量。
        boolean usable = net > Math.max(1, Math.abs(sales) * .001);
        if (!usable) notes.add("净利润非正或接近零");
        if (flow < 0) notes.add("经营现金流为负");
        var disclosure = List.of(income,prior,cash).stream().map(i -> date(i,"report_date_ms"))
                .max(LocalDate::compareTo).orElseThrow();
        return new FinancialFacts(disclosure.toString(),
                base > 0 ? growth(fields,"operating_income_yoy_growth_ratio",sales,base) : null,
                last > 0 ? growth(fields,"parent_holder_net_profit_yoy_growth_ratio",parent,last) : null,
                number(fields.get("index_deduct_weighted_avg_roe")),
                usable ? flow / net : null,
                number(fields.get("assets_debt_ratio")),notes);
    }
}
