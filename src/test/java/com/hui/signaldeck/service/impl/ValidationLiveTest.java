package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.integration.fuyao.FuyaoData.Candle;
import com.hui.signaldeck.selection.StrategyValidation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.*;
import java.util.*;
import static com.hui.signaldeck.selection.StrategyValidation.*;
import static org.junit.jupiter.api.Assertions.*;

/** 只读价格链路冒烟测试。取一组已结束的交易窗口验算，不生成或写入历史选股信号。 */
@SpringBootTest(properties="selection.validation-boards=")
@EnabledIfSystemProperty(named="validation.live",matches="true")
class ValidationLiveTest {
    @Autowired MarketServiceImpl market;

    @Test void historicalPrices() {
        var days = market.reference().calendar().orElseThrow().stream().sorted()
                .filter(d -> d.isBefore(LocalDate.now(MarketReference.SHANGHAI))).toList();
        var sessions = days.subList(days.size()-60,days.size());
        String code = "600519.SH";
        var batch = new Batch("sample","881273.TI","白酒",days.get(days.size()-61),"sample",null,null,
                "UNAVAILABLE",List.of(new Stock(code,"测试",7,null,true,false)));
        var prices = new HashMap<String,Map<LocalDate,Candle>>();
        for (var symbol : List.of(code,INDEX,batch.board())) {
            var data = market.history().selectionDays(List.of(symbol),sessions.get(0),sessions.get(59)).get(symbol);
            assertNotNull(data,symbol);
            var series = new TreeMap<LocalDate,Candle>();
            for (var c : data) series.put(Instant.ofEpochMilli(c.date_ms()).atZone(MarketReference.SHANGHAI).toLocalDate(),c);
            prices.put(symbol,series);
        }
        for (int h : WINDOWS) {
            var w = measure(batch,sessions,h,prices,null);
            assertTrue(w.pending().isEmpty(),w.pending().toString());
            var result = w.results().get(code);
            assertEquals(sessions.get(h-1),result.exit());
            double stock = ratio(prices.get(code),result);
            assertEquals(stock,result.gain(),1e-8);
            assertEquals(stock-ratio(prices.get(INDEX),result),result.indexExcess(),1e-8);
            assertEquals(stock-ratio(prices.get(batch.board()),result),result.industryExcess(),1e-8);
            System.out.printf("PILOT window=%d from=%s to=%s gain=%.4f sectorExcess=%.4f indexExcess=%.4f drawdown=%.4f%n",
                    h,result.entry(),result.exit(),stock,result.industryExcess(),result.indexExcess(),result.drawdown());
        }
    }

    private double ratio(Map<LocalDate,Candle> series,Outcome o) {
        var base = series.get(o.entry()).open_price();
        return series.get(o.exit()).close_price().subtract(base).divide(base,12,java.math.RoundingMode.HALF_UP).doubleValue()*100;
    }
}
