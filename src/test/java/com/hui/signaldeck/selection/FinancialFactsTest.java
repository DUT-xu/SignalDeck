package com.hui.signaldeck.selection;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

public class FinancialFactsTest {
    static LocalDate end = LocalDate.of(2026,9,30);
    static LocalDate day = end.plusDays(40);
    static long ms(LocalDate date) {
        return date.atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
    }

    public static JsonNode sample(String code, LocalDate end, int profit, int net, int previous) {
        return JsonMapper.builder().build().readTree("""
                {"income":{"item":[
                {"thscode":"%1$s","period_end_ms":%2$d,"report_date_ms":%3$d,"operating_income":110,"net_profit":%4$d,"parent_holder_net_profit":%5$d},
                {"thscode":"%1$s","period_end_ms":%6$d,"report_date_ms":%3$d,"operating_income":100,"parent_holder_net_profit":%7$d}]},
                "cash":{"item":[{"thscode":"%1$s","period_end_ms":%2$d,"report_date_ms":%3$d,"act_cash_flow_net":20}]},
                "indicators":{"thscode":"%1$s","report":"%8$s","abilities":[{"indicators":[
                {"index_id":"index_deduct_weighted_avg_roe","value":"12.5%%"},
                {"index_id":"calculate_operating_income_yoy_growth_ratio","value":"10.00"},
                {"index_id":"assets_debt_ratio","value":"40"}]}]}}
                """.formatted(code,ms(end),ms(end.plusDays(20)),net,profit,ms(end.minusYears(1)),previous,FinancialFacts.period(end)));
    }

    @Test void disclosureAndCode() {
        var data = sample("A",end,12,10,10);
        assertThrows(IllegalArgumentException.class,()->FinancialFacts.parse(data,"B",end,day));
        assertThrows(IllegalArgumentException.class,()->FinancialFacts.parse(data,"A",end,end.plusDays(20)));
        var f = FinancialFacts.parse(data,"A",end,day);
        assertEquals(10,f.revenue());
        assertEquals(20,f.profit(),1e-9);
        assertEquals(12.5,f.roe());
        assertEquals(2,f.cashRatio());
        assertEquals(end,FinancialFacts.commonEnd(day));
    }

    @Test void lossesAndMissing() {
        var f = FinancialFacts.parse(sample("A",end,12,0,-10),"A",end,day);
        assertNull(f.profit());
        assertNull(f.cashRatio());
        assertEquals(2,f.notes().size());
        var loss = FinancialFacts.parse(sample("A",end,-10,-2,10),"A",end,day);
        assertTrue(loss.notes().contains("转亏"));
        assertEquals(-200,loss.profit());
        var missing = JsonMapper.builder().build().readTree(sample("A",end,10,10,10).toString().replace("assets_debt_ratio","unrelated"));
        assertThrows(IllegalArgumentException.class,()->FinancialFacts.parse(missing,"A",end,day));
    }
}
