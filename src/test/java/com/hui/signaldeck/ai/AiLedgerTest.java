package com.hui.signaldeck.ai;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.SystemMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static com.hui.signaldeck.ai.AiLedger.Kind.*;
import static com.hui.signaldeck.ai.AiLedger.Outcome.*;

class AiLedgerTest {
    @TempDir Path dir;
    private static final long NOW = Instant.parse("2026-01-01T15:59:59Z").toEpochMilli();

    private AiLedger ledger(long user, long global, String money) {
        return new AiLedger(dir.resolve("usage").toString(), user, global, 4000, 1000, 5, 10,
                new BigDecimal(money), BigDecimal.ONE, BigDecimal.TEN);
    }

    @Test void durableReservationAndShanghaiDay() throws Exception {
        var first = ledger(5000,10000,"0");
        String id;
        try {
            id = first.reserve(1, TECHNICAL, NOW);
            assertNotNull(id);
            assertNull(first.reserve(1, SELECTION, NOW));
        } finally { first.close(); }
        var next = ledger(5000,10000,"0");
        try {
            assertNull(next.reserve(1, FINANCE, NOW));
            assertNotNull(next.reserve(2, TECHNICAL, NOW));
            assertNull(next.reserve(3, FINANCE, NOW));
            next.settle(id, CANCELLED, true, null);
            next.settle(id, DONE, false, null);
            assertNull(next.reserve(1, SELECTION, NOW));
            assertNotNull(next.reserve(1, TECHNICAL, NOW + 1000));
        } finally { next.close(); }
    }

    @Test void financialBudgetAndIdempotentSettlement() throws Exception {
        // 价格是测试值。预留 14000 微元，实际 2000 微元。
        var l = ledger(50000,100000,"0.016");
        try {
            String id = l.reserve(1, TECHNICAL, NOW);
            assertNotNull(id);
            assertNull(l.reserve(2, FINANCE, NOW));
            l.settle(id, DONE, true, new TokenUsage(1000,100));
            l.settle(id, FAILURE, true, null);
            String second = l.reserve(2, FINANCE, NOW);
            assertNotNull(second);
            l.settle(second, FAILURE, false, null);
            String third = l.reserve(3, SELECTION, NOW);
            assertNotNull(third);
            l.settle(third, FAILURE, true, new TokenUsage(0,0));
            assertNull(l.reserve(4, TECHNICAL, NOW));
        } finally { l.close(); }
        assertThrows(IllegalArgumentException.class, () -> new AiLedger("unused",1,1,4000,1,1,1,
                BigDecimal.ONE,BigDecimal.ZERO,BigDecimal.ONE));
    }

    @Test void parallelReservationsNeverOverbook() throws Exception {
        var l = ledger(5000,10000,"0");
        var pool = Executors.newFixedThreadPool(8);
        try {
            var requests = IntStream.range(0,12).mapToObj(i -> (Callable<String>)
                    () -> l.reserve(i, TECHNICAL, NOW)).toList();
            int accepted = 0;
            for (var response : pool.invokeAll(requests)) if (response.get() != null) accepted++;
            assertEquals(2, accepted);
        } finally { pool.shutdownNow(); l.close(); }
    }

    @Test void unavailableStorageAndOversizeFailClosed() throws Exception {
        var file = Files.createFile(dir.resolve("file"));
        var l = new AiLedger(file.resolve("invalid").toString(),50000,100000,8192,1400,30,500,
                BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO);
        try {
            assertNull(l.reserve(1, TECHNICAL, NOW));
            assertTrue(l.fits("正常输入"));
            assertFalse(l.fits("测".repeat(3000)));
            for (var m : TechnicalAgent.class.getMethods()) {
                var system = m.getAnnotation(SystemMessage.class);
                if (system != null)
                    assertTrue(String.join(system.delimiter(), system.value()).getBytes(UTF_8).length + 256
                            <= AiLedger.PROMPT_BYTES, m.getName());
            }
            assertThrows(IllegalArgumentException.class,
                    () -> TechnicalAgent.create("https://invalid.example","fake","demo",1000,10));
        } finally { l.close(); }
    }

    @Test void dailyCallsPersistEvenWhenFactsFail() throws Exception {
        var l = ledger(50000,100000,"0");
        try {
            for (int i=0;i<5;i++) {
                String id = l.reserve(1, TECHNICAL, NOW);
                assertNotNull(id);
                l.settle(id, FAILURE, false, null);
            }
        } finally { l.close(); }
        var reopened = ledger(50000,100000,"0");
        try {
            assertNull(reopened.reserve(1, TECHNICAL, NOW));
            assertNotNull(reopened.reserve(2, TECHNICAL, NOW));
        } finally { reopened.close(); }
    }
}
