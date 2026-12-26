package com.hui.signaldeck.selection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfSystemProperty(named="financial.live", matches=".+")
class FinancialLiveTest {
    @Autowired FinancialPilot pilot;
    @Autowired CombinedSelection combined;
    @Autowired com.hui.signaldeck.service.impl.IndustrySelection technical;

    @Test void comparePublished() {
        for (String board : System.getProperty("financial.live").split(",")) {
            var report = pilot.latest(board);
            assertNotNull(report);
            var result = pilot.compare(report);
            System.out.printf("PILOT %s %s %d/%d %s %s%n",board,result.mode(),result.complete(),
                    result.scored(),result.pending(),result.candidates());
            assertNotEquals("LOW_COVERAGE",result.mode());
            assertEquals(result,pilot.compare(report));
            var view = combined.view(board,report.runId(),null);
            assertEquals(result.mode(),view.state());
            for (var entry : view.entries()) {
                var evidence = combined.evidence(report.runId(),entry.stock().code());
                assertEquals(61,technical.withCandles(evidence.detail()).candles().size());
            }
        }
    }
}
