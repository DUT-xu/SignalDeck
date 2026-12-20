package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.integration.fuyao.*;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.selection.SelectionScore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"selection.enabled=true","selection.warm-boards="})
@TestPropertySource("classpath:market-test.properties")
@Sql("file:doc/sql/selection.sql")
class IndustrySelectionTest {
    @Autowired SelectionMapper db;
    @Autowired TransactionTemplate tx;
    private final List<LocalDate> days = LocalDate.now(MarketReference.SHANGHAI).minusDays(100)
            .datesUntil(LocalDate.now(MarketReference.SHANGHAI).minusDays(1))
            .filter(d -> d.getDayOfWeek().getValue() < 6).sorted(Comparator.reverseOrder()).limit(61).sorted().toList();

    private List<Candle> bars(int mode) {
        return IntStream.rangeClosed(0,60).mapToObj(i -> {
            var p = BigDecimal.valueOf(mode == 0 ? 100 : mode == 2 && i==60 ? 200 : 100+i);
            return new Candle(days.get(i).atStartOfDay(MarketReference.SHANGHAI).toInstant().toEpochMilli(),
                    p,p,p,p,BigDecimal.TEN,BigDecimal.valueOf(500000000));
        }).toList();
    }

    @Test void formula() {
        var flat = SelectionScore.calculate(bars(0),0);
        assertEquals(5,flat.raw(),1e-9);
        assertEquals(.5,flat.metrics().risingShare());
        assertEquals(10,SelectionScore.calculate(bars(1),0).raw(),1e-9);
        assertFalse(SelectionScore.calculate(bars(2),0).exclusions().isEmpty());
        var drop = new ArrayList<>(bars(0));
        BigDecimal p = BigDecimal.valueOf(85);
        drop.set(60,new Candle(0L,p,p,p,p,BigDecimal.valueOf(21),BigDecimal.TEN));
        var score = SelectionScore.calculate(drop,0);
        assertEquals(15,score.metrics().drawdown());
        assertEquals(0,score.parts().protection());
        assertEquals(1,score.exclusions().size());
        assertTrue(score.risks().get(0).contains("放量"));
    }

    @Test void publishAndReload() throws Exception {
        var client = mock(FuyaoClient.class);
        var market = new MarketServiceImpl(client,15);
        var service = new IndustrySelection(market,client,db,tx);
        String board = "886042.TI";
        var members = IntStream.rangeClosed(1,13).mapToObj(i ->
                new Security("6000%02d.SH".formatted(i),i==13 ? "*ST测试" : "股票"+i,"a-share")).toList();
        when(client.directory(0,1000)).thenReturn(members);
        when(client.calendar(any(),any())).thenReturn(days.stream().map(d ->
                new TradingDay(d.format(DateTimeFormatter.BASIC_ISO_DATE))).toList());
        when(client.sectorCatalog("industry")).thenReturn(List.of(new Security(board,"示例行业",null)));
        when(client.constituents(board)).thenReturn(members);
        when(client.history(eq(true),anyList(),eq("1d"),anyLong(),anyLong(),isNull()))
                .thenReturn(List.of(new Group(board,0L,bars(0))));
        when(client.history(eq(false),anyList(),eq("1d"),anyLong(),anyLong(),eq("forward")))
                .thenAnswer(call -> {
                    List<String> codes = call.getArgument(1);
                    assertTrue(codes.size()<=10);
                    return codes.stream().filter(c -> !c.equals("600012.SH"))
                            .map(c -> new Group(c,0L,bars(c.equals("600011.SH") ? 2 : 1))).toList();
                });
        try {
            var view = service.read(board,1);
            for (int i=0; i<100 && view.state().equals("GENERATING"); i++) {
                Thread.sleep(50);
                view = service.read(board,1);
            }
            assertEquals("READY",view.state());
            var report = view.published();
            assertEquals(1,report.excluded());
            assertEquals(1,report.missing());
            assertEquals(11,report.scored());
            assertEquals(5,report.candidates().size());
            assertEquals("600001.SH",report.candidates().get(0).code());
            assertEquals(1,report.filtered().size());
            String id = report.runId();
            assertEquals(61,service.detail(id,"600001.SH").candles().size());
            assertThrows(BusinessException.class,() -> service.detail(id,"600011.SH"));
            db.saveText(id,"600001.SH","v1","测试");
            assertEquals("测试",db.cached(id,"600001.SH","v1"));
            assertNull(db.cached(id,"600001.SH","v2"));
            verify(client,times(1)).constituents(board);
            when(client.constituents(board)).thenReturn(members.subList(0,9));
            var low = service.generate(board,"示例行业",days,"retry");
            assertTrue(low.candidates().isEmpty());
            assertEquals(id,service.read(board,2).published().runId());
        } finally {
            service.close();
            market.close();
        }
    }
}
