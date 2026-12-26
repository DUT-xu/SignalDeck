package com.hui.signaldeck.selection;

import com.hui.signaldeck.integration.fuyao.FuyaoData.Candle;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static com.hui.signaldeck.selection.StrategyValidation.*;
import static org.junit.jupiter.api.Assertions.*;

class StrategyValidationTest {
    private final LocalDate day = LocalDate.of(2026,1,5);
    private final List<LocalDate> dates = List.of(day.plusDays(1),day.plusDays(2),day.plusDays(3),
            day.plusDays(4),day.plusDays(7),day.plusDays(8));
    private final Batch b = new Batch("x","industry","行业",day,"v1","v2","2025-3","COMBINED",List.of(
            new Stock("a","甲",9.9,6.9,true,false),new Stock("b","乙",6.9,10.0,false,true)));

    private Map<LocalDate,Candle> series(int open,int... closes) {
        var map = new HashMap<LocalDate,Candle>();
        for (int i=0;i<closes.length;i++) map.put(dates.get(i),new Candle(0L,BigDecimal.valueOf(open),
                null,null,BigDecimal.valueOf(closes[i]),closes[i]==0?BigDecimal.ZERO:BigDecimal.TEN,null));
        return map;
    }

    @Test void nextOpenAndMatchedBenchmarks() {
        var prices = Map.of("a",series(100,120,110,90,108,110,130),"b",series(100,0,100,110,110,110,120),
                INDEX,series(100,100,100,100,100,102,104),"industry",series(100,100,100,100,100,105,107));
        assertThrows(IllegalArgumentException.class,()->measure(b,dates,10,prices,null));
        assertThrows(IllegalArgumentException.class,()->measure(b,List.of(day),1,prices,null));
        var w = measure(b,dates,5,prices,null);
        var a = w.results().get("a");
        assertEquals(10,a.gain(),1e-8);
        assertEquals(25,a.drawdown(),1e-8);
        assertEquals(5,a.industryExcess(),1e-8);
        assertEquals(8,a.indexExcess(),1e-8);
        var second = w.results().get("b");
        assertEquals(dates.get(1),second.entry());
        assertEquals(dates.get(5),second.exit());
        assertEquals(13,second.industryExcess(),1e-8);
        var result = compare(List.of(stats(b,w)));
        assertEquals(1,result.pairedBatches());
        assertEquals(10,result.pairedReturnDelta(),1e-8);
        assertEquals(-25,result.pairedDrawdownDelta(),1e-8);
        assertEquals(100,result.groups().get("onlyV2").beatIndexRate());
        assertEquals(1,result.groups().get("v2/9-10").samples());
    }

    @Test void missingDataNeverCountsAsZero() {
        var prices = Map.of("a",series(100,90,95,98,100,100),"b",series(100,100,0,90,100,100),
                INDEX,series(100,100,100,100,100,100),"industry",series(100,100,100,100,100,100));
        var w = measure(b,dates,5,prices,null);
        assertEquals("PRICE_GAP",w.pending().get("b"));
        assertEquals(10,w.results().get("a").drawdown(),1e-8);
        var stats = compare(List.of(stats(b,w)));
        assertNull(stats.pairedReturnDelta());
        assertFalse(stats.groups().containsKey("v2"));
        assertEquals(0,stats.groups().get("v1").positiveRate());
        var revised = new HashMap<>(prices);
        revised.put("a",series(100,150,150,150,150,150));
        revised.put("b",series(100,100,105,110,95,90));
        var completed = measure(b,dates,5,revised,w);
        assertEquals(w.results().get("a"),completed.results().get("a"));
        assertTrue(completed.pending().isEmpty());
        revised.remove(INDEX);
        assertEquals("BENCHMARK_GAP",measure(b,dates,5,revised,null).pending().get("a"));
        assertEquals("ENTRY_GAP",measure(b,dates,5,Map.of(),null).pending().get("a"));
        assertTrue(compare(List.of()).groups().isEmpty());
    }

    @Test void pairByIndustryDayInsteadOfPoolingUnequalPickCounts() {
        var one = new Totals(1,10,8,7,2,1,1,1);
        var five = new Totals(5,0,-10,-15,25,0,0,0);
        var first = new DayStats("one",day,"COMBINED",6,0,1,5,true,Map.of("v1",one,"v2",five));
        var second = new DayStats("two",day,"COMBINED",1,0,1,1,true,Map.of("v1",one,"v2",one));
        var fallback = new DayStats("three",day,"LOW_COVERAGE",5,0,5,0,false,Map.of("v1",five));
        var result = compare(List.of(first,second,fallback));
        assertEquals(2,result.pairedBatches());
        assertEquals(10,result.pairedV1().meanReturn());
        assertEquals(5,result.pairedV2().meanReturn());
        assertEquals(50,result.pairedV2().positiveRate());
        assertEquals(-5,result.pairedReturnDelta());
        assertEquals(1.5,result.pairedDrawdownDelta());
        assertEquals(7,result.groups().get("v1").samples());
        assertEquals(6,result.groups().get("v2").samples());
    }
}
