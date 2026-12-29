package com.hui.signaldeck.ai;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 仅隐私正则读取去掉受控数值的副本。预算、词库、附加审核器和模型均读取原始载荷。 */
final class ModelInput {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final class InvalidFacts extends IllegalArgumentException {}

    final String text;
    final String privacyText;

    private ModelInput(String text, String privacyText) {
        this.text = text;
        this.privacyText = privacyText;
    }

    static ModelInput technical(String question, Map<String,Object> model) {
        var copy = new LinkedHashMap<String,Object>();
        for (var entry : model.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if ("标的".equals(key)) {
                if (!(value instanceof String code) || !AiRequests.validCode(code)) throw new InvalidFacts();
                copy.put(key,code);
                continue;
            }
            if (!Set.of("日线","周线","月线").contains(key)) throw new InvalidFacts();
            if ("暂无可用数据".equals(value)) {
                copy.put(key,value);
                continue;
            }
            if (!(value instanceof Map<?,?> metrics)) throw new InvalidFacts();
            var fields = new LinkedHashMap<String,Object>();
            metrics.forEach((label,metric) -> {
                if (!(label instanceof String name)) throw new InvalidFacts();
                if (FactCheck.technicalUnit(name) != null) {
                    validateNumber(name,metric);
                    fields.put(name,0);
                } else if (Set.of("截至","近20期最高日期","近20期最低日期").contains(name)
                        && metric instanceof String date && SelectionNarrative.validDate(date)) {
                    fields.put(name,date);
                } else throw new InvalidFacts();
            });
            copy.put(key,fields);
        }
        if (!copy.containsKey("标的") || !(copy.get("日线") instanceof Map<?,?> day) || day.isEmpty())
            throw new InvalidFacts();
        String prefix = "预设任务：" + question + "\n<facts>";
        return new ModelInput(prefix + JSON.writeValueAsString(model) + "</facts>",
                prefix + JSON.writeValueAsString(copy) + "</facts>");
    }

    private static void validateNumber(String label, Object value) {
        if (!(value instanceof Integer || value instanceof Long || value instanceof Double
                || value != null && value.getClass() == BigDecimal.class)) throw new InvalidFacts();
        if (!Double.isFinite(((Number)value).doubleValue())) throw new InvalidFacts();
        BigDecimal n = value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
        boolean valid = switch (label) {
            case "成交额元","成交量股","成交量相对前5期均量倍数" -> n.signum() >= 0;
            case "有效根数" -> n.signum() > 0 && n.stripTrailingZeros().scale() <= 0;
            case "收" -> n.signum() > 0;
            case "RSI14","K","D" -> n.signum() >= 0 && n.compareTo(BigDecimal.valueOf(100)) <= 0;
            default -> true; // DIF、涨跌幅、J 和布林下轨等允许为负。
        };
        if (!valid) throw new InvalidFacts();
    }

    static ModelInput selection(SelectionNarrative narrative) {
        var facts = narrative.facts();
        if (!AiRequests.validCode(facts.get("标的")) || !SelectionNarrative.validDate(facts.get("截止")))
            throw new InvalidFacts();
        var copy = new LinkedHashMap<String,String>();
        facts.forEach((label,value) -> {
            if (value == null) throw new InvalidFacts();
            switch (label) {
                case "标的","截止" -> copy.put(label,value);
                case "财报期" -> {
                    if (!value.matches("[0-9]{4}-[1-4]")) throw new InvalidFacts();
                    copy.put(label,value);
                }
                case "披露日" -> {
                    if (!SelectionNarrative.validDate(value)) throw new InvalidFacts();
                    copy.put(label,value);
                }
                case "财报限制" -> {
                    if (!"部分指标存在可比性限制".equals(value)) throw new InvalidFacts();
                    copy.put(label,value);
                }
                default -> {
                    String unit = selectionUnit(label);
                    if ("不可比".equals(value)) copy.put(label,value);
                    else {
                        if (!value.endsWith(unit)) throw new InvalidFacts();
                        String number = value.substring(0,value.length()-unit.length());
                        if (!number.matches("-?[0-9]+\\.[0-9]{2}")) throw new InvalidFacts();
                        if (("近20日成交额中位数".equals(label) || "当日成交量相对前5日均量".equals(label))
                                && new BigDecimal(number).signum() < 0) throw new InvalidFacts();
                        copy.put(label,"0.00" + unit);
                    }
                }
            }
        });
        return new ModelInput(JSON.writeValueAsString(facts),JSON.writeValueAsString(copy));
    }

    private static String selectionUnit(String label) {
        return switch (label) {
            case "收盘","MA20","MA60","5日前MA20" -> "元";
            case "相对行业" -> "个百分点";
            case "近20日成交额中位数" -> "亿元";
            case "当日成交量相对前5日均量","经营现金流净额与净利润之比","经营现金流净额与净利润之比行业中位数" -> "倍";
            case "近20日涨跌幅","行业同期涨跌幅","近10日上涨日成交额占比（平盘折半）","近20日最大回撤","收盘相对MA20偏离",
                    "营收同比","归母净利润同比","扣非加权净资产回报率","资产负债率",
                    "营收同比行业中位数","归母净利润同比行业中位数","扣非加权净资产回报率行业中位数","资产负债率行业中位数" -> "%";
            default -> throw new InvalidFacts();
        };
    }
}
