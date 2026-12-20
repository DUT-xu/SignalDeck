package com.hui.signaldeck.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

/** 手动联调本机数据库和真实行情。仅显式指定行业名时启用，不调用模型。 */
@EnabledIfSystemProperty(named="selection.live",matches=".+")
@SpringBootTest
class SelectionLiveTest {
    @Autowired IndustrySelection selection;

    @Test void liveIndustry() throws InterruptedException {
        var board = selection.boards().entrySet().stream()
                .filter(e -> e.getValue().equals(System.getProperty("selection.live"))).findFirst().orElseThrow();
        var view = selection.read(board.getKey(),-2L);
        for (int i=0; i<90 && view.state().equals("GENERATING"); i++) {
            Thread.sleep(2000);
            view = selection.read(board.getKey(),-2L);
        }
        var report = view.withheld() != null ? view.withheld() : view.published();
        if (report != null) System.out.printf("Selection %s %s %s total=%d scored=%d gaps=%s picks=%d%n",
                board,view.state(),report.date(),report.total(),report.scored(),report.gaps(),report.candidates().size());
        assertEquals("READY",view.state());
        for (var p : report.candidates()) assertEquals(61,selection.detail(report.runId(),p.code()).candles().size());
    }
}
