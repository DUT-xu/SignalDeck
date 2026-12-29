package com.hui.signaldeck.service.impl;

import com.hui.signaldeck.integration.fuyao.*;
import com.hui.signaldeck.integration.fuyao.FuyaoData.*;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.mapper.FinancialMapper;
import com.hui.signaldeck.selection.FinancialPilot;
import com.hui.signaldeck.selection.FinancialFacts;
import com.hui.signaldeck.selection.FinancialFactsTest;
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
@Sql({"file:doc/sql/selection.sql","file:doc/sql/selection-financial.sql","file:doc/sql/selection-validation.sql"})
class IndustrySelectionTest {
    @Autowired com.hui.signaldeck.mapper.ValidationMapper validation;
    @Autowired com.hui.signaldeck.selection.ValidationController authenticatedApi;
    @Autowired SelectionMapper db;
    @Autowired FinancialMapper financial;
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
            assertEquals(1,db.replaceRejected(id,"600001.SH","v1","测试","复核替换"));
            assertEquals(0,db.replaceRejected(id,"600001.SH","v1","测试","并发写入"));
            assertEquals("复核替换",db.cached(id,"600001.SH","v1"));
            assertNull(db.cached(id,"600001.SH","v2"));
            verify(client,times(1)).constituents(board);
            var pilot = new FinancialPilot(financial,db,client,"");
            var end = FinancialFacts.commonEnd(LocalDate.parse(report.date()));
            var period = FinancialFacts.period(end);
            when(client.financials(anyString(),eq(period))).thenAnswer(call -> {
                String code = call.getArgument(0);
                return FinancialFactsTest.sample(code,end,10,10,10);
            });
            // 两只缺失时不足十家。第二轮只重试缺失项，已有快照与技术榜保持不变。
            for (String code : List.of("600001.SH","600002.SH")) {
                when(client.financials(code,period)).thenReturn(FinancialFactsTest.sample("wrong",end,10,10,10))
                        .thenReturn(FinancialFactsTest.sample(code,end,10,10,10));
            }
            var fallback = pilot.compare(report);
            assertEquals("LOW_COVERAGE",fallback.mode());
            assertEquals(9,fallback.complete());
            assertEquals(report.candidates().stream().map(IndustrySelection.Pick::code).toList(),fallback.candidates());
            var combined = pilot.compare(report);
            assertEquals("COMBINED",combined.mode());
            assertEquals(11,combined.ranking().size());
            assertEquals(1.25,combined.ranking().get(0).parts().sum(),1e-9);
            assertFalse(combined.candidates().contains("600011.SH"));
            assertEquals(combined,pilot.compare(report));
            verify(client,times(13)).financials(anyString(),eq(period));
            var combinedService = new com.hui.signaldeck.selection.CombinedSelection(pilot,financial);
            var result = combinedService.view(board,id,null);
            assertEquals("COMBINED",result.state());
            assertNotNull(result.publishedAt());
            assertEquals(5,result.entries().size());
            assertEquals(12.5,result.medians().get("roe"));
            assertEquals(2.0,result.medians().get("cash"));
            assertEquals("STALE",combinedService.view(board,"old",1L).state());
            assertThrows(BusinessException.class,()->combinedService.evidence(id,"600011.SH"));
            assertEquals(61,combinedService.evidence(id,"600001.SH").detail().candles().size());
            combinedService.close();
            verifyValidation(service,pilot,board);
            when(client.constituents(board)).thenReturn(members.subList(0,9));
            var low = service.generate(board,"示例行业",days,"retry");
            assertTrue(low.candidates().isEmpty());
            assertEquals(id,service.read(board,2).published().runId());
            assertNotNull(service.read(board,2).publishedAt());
            assertEquals(java.time.LocalTime.of(15,15),java.time.Instant.ofEpochMilli(view.cutoffAt())
                    .atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalTime());
        } finally {
            service.close();
            market.close();
        }
    }

    private void verifyValidation(IndustrySelection service,FinancialPilot pilot,String board) {
        var market = mock(MarketServiceImpl.class);
        var reference = mock(MarketReference.class);
        var history = mock(MarketHistory.class);
        when(market.reference()).thenReturn(reference);
        when(market.history()).thenReturn(history);
        var day = days.get(60);
        assertThrows(BusinessException.class,()->authenticatedApi.batch(board,day,1));
        var api = new com.hui.signaldeck.selection.ValidationController(validation);
        var calendar = new ArrayList<>(days);
        var future = day.plusDays(1).datesUntil(day.plusDays(101))
                .filter(d -> d.getDayOfWeek().getValue()<6).limit(60).toList();
        calendar.addAll(future);
        when(reference.calendar()).thenReturn(Optional.of(Set.copyOf(calendar)));
        var job = new ValidationJob(market,service,pilot,validation,tx,board);
        var clock = Clock.fixed(day.atTime(17,0).atZone(MarketReference.SHANGHAI).toInstant(),MarketReference.SHANGHAI);
        try {
            job.run(Clock.offset(clock,Duration.ofHours(-3)));
            assertNull(validation.frozen(board,day));
            job.run(clock);
            var raw = validation.frozen(board,day);
            assertNotNull(raw);
            job.run(clock);
            assertEquals(raw,validation.frozen(board,day));
            assertEquals("COMBINED",api.batch(board,day,1).getData().batch().mode());
            assertNull(api.batch(board,day,1).getData().window());
            var waiting = api.statistics("",day,day,20).getData();
            assertEquals(1,waiting.tracked().size());
            assertEquals(day,waiting.tracked().get(0).day());
            assertTrue(waiting.batches().isEmpty());
            var bars = future.stream().map(d -> new Candle(d.atStartOfDay(MarketReference.SHANGHAI).toInstant().toEpochMilli(),
                    BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN)).toList();
            when(history.selectionDays(anyList(),any(),any())).thenAnswer(call -> {
                List<String> codes = call.getArgument(0);
                LocalDate until = call.getArgument(2);
                var data = new HashMap<String,List<Candle>>();
                for (String code : codes)
                    if (!code.equals("600001.SH") || !until.equals(future.get(0))) data.put(code,bars);
                return data;
            });
            job.settle(calendar.subList(0,62));
            assertEquals(1,api.statistics(board,day,day,1).getData().comparison().missing());
            assertNull(api.batch(board,day,5).getData().window());
            job.settle(calendar.subList(0,63));
            assertEquals(0,api.statistics(board,day,day,1).getData().comparison().missing());
            job.settle(calendar);
            job.settle(calendar);
            for (int h : com.hui.signaldeck.selection.StrategyValidation.WINDOWS) {
                var summary = api.statistics("",day,day,h).getData().comparison();
                assertEquals(1,summary.pairedBatches());
                assertEquals(future.get(h-1),api.statistics(board,day,day,h).getData().batches().get(0).lastExit());
                assertEquals(11,summary.samples());
                assertEquals(5,summary.groups().get("v2").samples());
                assertEquals(0,summary.pairedReturnDelta());
                assertEquals(future.get(h-1),api.batch(board,day,h).getData().window().results().get("600001.SH").exit());
            }
            assertTrue(validation.open(future.get(59)).isEmpty());
            assertThrows(BusinessException.class,()->api.statistics(board,day,day,3));
            assertThrows(BusinessException.class,()->api.statistics(board,day,day.minusDays(1),5));
        } finally { job.close(); }
    }
}
