package com.hui.signaldeck.integration.fuyao;

import com.hui.signaldeck.service.impl.MarketServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 仅显式运行 mvnw -Dtest=FuyaoLiveIT test 时联调真实上游，默认测试不消耗接口额度。
 * 仅加载客户端和 local 配置，无需连接数据库，不记录密钥及行情样本。
 */
@ActiveProfiles("local")
@SpringBootTest(classes = FuyaoClient.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
class FuyaoLiveIT {
    /** 只访问行情端点，验证 AI 使用的事实摘要，无需 DeepSeek 密钥。 */
    @Test void verifyTechnicalFacts(@Autowired FuyaoClient api) {
        var facts = new com.hui.signaldeck.ai.TechnicalFacts(new MarketServiceImpl(api, 15)).collect("600519.SH");
        for (String period : List.of("日线", "周线", "月线")) {
            var data = assertInstanceOf(java.util.Map.class, facts.summary().get(period), period);
            assertEquals(data.get("有效根数"), facts.charts().get(period).size());
            assertTrue(data.containsKey("MA60") && data.containsKey("MACD柱"), period);
        }
    }

    @Test void verifyStockDetails(@Autowired FuyaoClient api) {
        String code = "600519.SH";
        var market = new MarketServiceImpl(api, 15);
        LocalDate end = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        int[] days = {300, 1260, 3600};
        int i = 0;
        for (String period : List.of("1d", "1w", "1mo")) {
            var rows = market.bars(code, period, end.minusDays(days[i++]).toString(), end.toString(), "forward").bars();
            System.out.println(period + " bars=" + rows.size());
            assertTrue(rows.size() >= 119);
        }
        var metrics = market.valuation(code);
        assertNotNull(metrics.peTtm());
        assertNotNull(metrics.pbMrq());
    }

    @Test void verifyOverviewTrends(@Autowired FuyaoClient api) {
        var quotes = new MarketServiceImpl(api, 15).overview().items();
        assertEquals(10, quotes.size());
        for (var quote : quotes) {
            assertNotNull(quote.lastPrice(), quote.thscode());
            assertNotNull(quote.name(), quote.thscode());
            var closes = quote.recentCloses();
            assertEquals(30, closes.size(), quote.thscode());
            for (int i = 1; i < closes.size(); i++)
                assertTrue(closes.get(i).dateMs() > closes.get(i - 1).dateMs());
        }
    }

    @Test void verifyTopicImages(@Autowired FuyaoClient api) {
        var service = new MarketServiceImpl(api, 15);
        var topic = service.news("topics","","","","").items().stream()
                .filter(item -> item.cover().endsWith(".jpg")).findFirst().orElseThrow();
        String file = topic.cover().substring(topic.cover().lastIndexOf('/') + 1);
        for (boolean featured : List.of(false, true)) {
            var result = service.newsCover(file, featured);
            assertNotNull(result);
            assertSame(result, service.newsCover(file, featured));
            System.out.printf("featured=%s bytes=%d%n", featured, result.length);
        }
    }

    @Test void verifyNews(@Autowired FuyaoClient api) {
        assertTrue(api.enabled());
        var service = new MarketServiceImpl(api, 15);
        var first = service.news("flash","","","","").items().get(0);
        assertFalse(first.detailId().isBlank());
        assertFalse(service.newsDetail("article", first.detailId()).title().isBlank());
        service.news("flash",first.seq(),first.time().toString(),"","");
        assertFalse(service.news("notices","","","","").items().isEmpty());
        var notice = service.news("notices","","","","600519.SH").items().get(0);
        assertFalse(service.newsDetail("notice", notice.detailId()).title().isBlank());
        assertFalse(service.news("topics","","","","").items().isEmpty());
        var moves = service.news("moves","","","","").items();
        System.out.printf("news moves=%d with ticker=%d%n", moves.size(),
                moves.stream().filter(item -> item.title().matches("[0-9]{6}.*")).count());
    }

    @Test void verifyIndustries(@Autowired FuyaoClient api) {
        assertTrue(api.enabled(), "请确认 local 环境已启用行情并配置 FUYAO_API_KEY");
        var codes = List.of("600519.SH", "300750.SZ", "600036.SH");
        var groups = api.industries(codes);
        for (String code : codes) {
            assertTrue(groups.stream().anyMatch(group -> code.equals(group.thscode())
                    && group.index_list().stream().anyMatch(i -> "industry".equals(i.type())
                    && i.name() != null && !i.name().isBlank())), "缺少行业归属 " + code);
        }
    }

    @Test void verifySectors(@Autowired FuyaoClient api) {
        assertTrue(api.enabled(), "请确认 local 环境已启用行情并配置 FUYAO_API_KEY");
        var service = new MarketServiceImpl(api, 15);
        for (String tag : List.of("industry", "cn_concept")) {
            long start = System.nanoTime();
            var result = service.sectors(tag, "changePct", "desc", 1, 10);
            System.out.printf("%s total=%d missing=%d elapsedMs=%d%n", tag, result.total(),
                    result.unavailableCount(), (System.nanoTime() - start) / 1_000_000);
            assertEquals(10, result.items().size());
            assertTrue(result.items().stream().anyMatch(row -> row.recentCloses().size() == 20));
            if (result.previousCloseOnly()) {
                assertTrue(result.items().stream().allMatch(row -> row.previousClose() != null && row.lastPrice() == null
                        && row.changePct() == null && row.volume() == null && row.turnover() == null));
            } else {
                assertTrue(result.items().stream().anyMatch(row -> row.lastPrice() != null && row.changePct() != null
                        && row.volume() != null && row.turnover() != null));
            }
        }
    }

    @Test void verifyGrantedCapabilities(@Autowired FuyaoClient api) {
        assertTrue(api.enabled(), "请确认 local 环境已启用行情并配置 FUYAO_API_KEY");
        var zone = ZoneId.of("Asia/Shanghai");
        var today = LocalDate.now(zone);
        var start = today.minusDays(90);
        long from = start.atStartOfDay(zone).toInstant().toEpochMilli();
        long to = System.currentTimeMillis();

        assertTrue(api.search("平安银行", 10).stream().anyMatch(s -> "000001.SZ".equals(s.thscode())));
        assertFalse(api.directory(0, 10).isEmpty());
        assertFalse(api.calendar(start, today).isEmpty());
        for (boolean index : new boolean[]{true, false}) {
            var codes = index ? List.of("000001.SH", "399001.SZ", "399006.SZ") : List.of("000001.SZ","600519.SH");
            var prices = api.snapshot(index, codes);
            for (var code : codes) {
                assertTrue(prices.item().stream().anyMatch(p -> code.equals(p.thscode()) && p.last_price() != null),
                        "快照缺少标的 " + code);
            }
            for (var interval : index ? List.of("1d") : List.of("1d","1w","1mo")) {
                var groups = api.history(index, codes, interval, from, to, index ? null : "forward");
                for (var code : codes) {
                    assertTrue(groups.stream().anyMatch(g -> code.equals(g.thscode()) && !g.item().isEmpty()),
                            "历史数据缺少标的 " + code + " " + interval);
                }
            }
        }
    }
}
