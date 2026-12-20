package com.hui.signaldeck.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.vo.market.MarketViews.*;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

import static com.hui.signaldeck.integration.fuyao.FuyaoClient.NewsEndpoint.*;
import static com.hui.signaldeck.service.impl.MarketReference.*;

/**
 * 将同花顺快讯、公告、异动和专题转换为统一的资讯列表与详情。
 * 列表按页、详情按篇缓存在当前进程内，缓存未命中时从上游加载。
 * <p>列表 ID 用于识别列表项，detailId 用于查询正文或解读，nextCursor 用于继续翻页。
 * 各栏目独立确定这三个字段的来源。</p>
 */
final class MarketNews {
    private final FuyaoClient client;
    private final Clock clock;

    /** 相同查询可跨用户复用。since 区分同一游标下的历史翻页和增量刷新。 */
    private record Query(String channel, String cursor, String since, String date, String stock) {}

    // 快讯和全市场公告共用 feeds，通过 channel 区分。个股正式公告单独缓存。
    private final Cache<Query, NewsPage> feeds = cache(256, 45);
    private final Cache<Query, NewsPage> notices = cache(128, 900);
    private final Cache<Query, NewsPage> moves = cache(16, 60);
    private final Cache<Query, NewsPage> topics = cache(64, 300);
    private final Cache<String, NewsDetail> details = cache(256, 21600);
    private static final Pattern ARTICLE_ID = Pattern.compile("/([a-zA-Z0-9_-]{1,128})[.]shtml$");
    private static final Pattern TICKER = Pattern.compile("[?&]thsHqCode=([0-9]{6})(?:&|$)");
    final TopicImages images = new TopicImages();

    /** size 限制缓存条目数，seconds 从写入时开始计算，读取不会延长有效期。 */
    private static <K,V> Cache<K,V> cache(int size, int seconds) {
        return Caffeine.newBuilder().maximumSize(size).expireAfterWrite(Duration.ofSeconds(seconds)).build();
    }

    MarketNews(FuyaoClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    /**
     * 校验栏目支持的查询条件，规范化股票代码和日期后再查缓存。可选参数留空时传空字符串。
     *
     * @param channel flash 快讯、notices 公告、moves 异动、topics 专题
     * @param cursor 首次查询留空。加载历史时原样传回上一页的 nextCursor，切换筛选条件时清空。
     *               快讯增量刷新时改传当前最新一条的 seq
     * @param since 仅用于快讯增量刷新，传入与 cursor 对应的同一条快讯的毫秒时间 time
     * @param date 仅用于异动，格式为 yyyy-MM-dd，默认取上海当天
     * @param rawCode 个股公告或异动的股票代码，留空查询全市场
     * @return 当前页及后续游标。truncated 表示上游截断了结果，与是否可翻页无关
     */
    NewsPage list(String channel, String cursor, String since, String date, String rawCode) {
        String stock = rawCode.isEmpty() ? "" : code(rawCode);
        if (index(stock) || !cursor.matches("[a-zA-Z0-9_.~+=-]{0,160}")) throw invalid();
        if (!stock.isEmpty() && !Set.of("notices", "moves").contains(channel)) throw invalid();
        if (!date.isEmpty() && !"moves".equals(channel)) throw invalid();
        if (!since.isEmpty() && !"flash".equals(channel)) throw invalid();
        if ("moves".equals(channel)) {
            LocalDate today = LocalDate.now(clock);
            // 先把默认日期展开再生成缓存键，避免跨上海零点后命中前一天的异动。
            if (date.isEmpty()) date = today.toString();
            try {
                if (!cursor.isEmpty() || date.length() != 10 || LocalDate.parse(date).isAfter(today)) throw invalid();
            } catch (DateTimeParseException e) { throw invalid(); }
        }
        var query = new Query(channel, cursor, since, date, stock);
        return switch (channel) {
            case "flash" -> feeds.get(query, this::flash);
            case "notices" -> stock.isEmpty() ? feeds.get(query, this::flash) : notices.get(query, this::notices);
            case "moves" -> moves.get(query, this::moves);
            case "topics" -> topics.get(query, this::topics);
            default -> throw invalid();
        };
    }

    /** 空数组表示没有资讯。缺少 items 或类型异常时抛出异常，避免把上游故障缓存为空页。 */
    private static JsonNode rows(JsonNode data) {
        if (!data.path("items").isArray()) throw FuyaoFailure.unavailable();
        return data.path("items");
    }

    private static String text(JsonNode row, String key) {
        return row.path(key).asString("").strip();
    }

    // 外链仅允许同花顺新闻和异动页面。无有效原文地址时仍可阅读摘要。
    private static String link(JsonNode row, String key) {
        try {
            URI url = URI.create(text(row, key));
            if (url.getHost() != null && url.getUserInfo() == null && url.getPort() == -1
                    && Set.of("http", "https").contains(url.getScheme() == null ? "" : url.getScheme())
                    && (url.getHost().equals("10jqka.com.cn") || url.getHost().endsWith(".10jqka.com.cn")))
                return url.toString();
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    // 仅有发布日期的公告按上海零点转换，页面只展示日期，避免把零点误作实际发布时间。
    private static Long time(String local) {
        try {
            return (local.length() == 10 ? LocalDate.parse(local).atStartOfDay()
                    : LocalDateTime.parse(local.replace(' ', 'T'))).atZone(SHANGHAI).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) { return null; }
    }

    /**
     * 快讯和全市场公告通过 tag_id 区分，首屏均从 seq=0 开始。
     * 历史翻页使用本页末条 seq。刷新快讯时用首条 seq 和发布时间请求新增内容，
     * 客户端需保留刷新前的历史游标，以便继续向下加载。
     */
    private NewsPage flash(Query q) {
        if (!q.cursor.isEmpty() && !q.cursor.matches("[0-9]{1,32}")) throw invalid();
        var params = new HashMap<String,Object>();
        params.put("tag_id", q.channel.equals("flash") ? 21103 : 34843);
        params.put("seq", q.cursor.isEmpty() ? "0" : q.cursor);
        if (!q.since.isEmpty()) {
            if (q.cursor.isEmpty() || !q.since.matches("[0-9]{10}000")) throw invalid();
            params.put("create_time_ms", q.since);
        }
        // 传入 since 时切换到增量接口，未传时查询首屏或历史页。
        var data = client.news(q.since.isEmpty() ? FLASH : REFRESH, params);
        var items = new ArrayList<NewsItem>();
        String next = null;
        for (var row : rows(data)) {
            var url = link(row, "encoded_url");
            // 文章详情使用原文路径中的 encoded_seq。提取失败仍保留列表项和摘要。
            var id = ARTICLE_ID.matcher(URI.create(url).getPath());
            next = text(row, "seq");
            String label = "";
            for (var tag : row.path("tags")) {
                if (tag.path("id").asInt() == 21111) label = "异动";
            }
            items.add(new NewsItem(text(row,"id"), text(row,"title"), text(row,"summary"),
                    row.path("create_time_ms").asLong(), url, next, id.find() ? id.group(1) : "", label, false, ""));
        }
        return new NewsPage(items, next, false);
    }

    /**
     * 指定股票时查询正式公告。seq 用于查询公告解读，翻页时将上游 next_ctime 作为 ctime 回传。
     * 时间游标可能包含小数或科学计数法，按字符串传递以避免数值转换损失精度。
     */
    private NewsPage notices(Query q) {
        var data = client.news(NOTICES, Map.of("thscode", q.stock, "limit", 20,
                "ctime", q.cursor.isEmpty() ? "0" : q.cursor));
        var items = new ArrayList<NewsItem>();
        for (var row : rows(data)) {
            String seq = text(row, "seq");
            items.add(new NewsItem(seq, text(row,"title"), "", time(text(row,"date")),
                    link(row,"pc_url"), null, seq, text(row,"type"), false, ""));
        }
        return new NewsPage(items, items.isEmpty() ? null : text(data,"next_ctime"), false);
    }

    // 专题可能置顶，保留上游顺序，并以 has_more 判断是否继续使用游标。
    private NewsPage topics(Query q) {
        var data = client.news(TOPICS, q.cursor.isEmpty() ? Map.of() : Map.of("cursor", q.cursor));
        var items = new ArrayList<NewsItem>();
        for (var row : rows(data)) {
            String label = text(row, "pin_label");
            if (label.isBlank() && row.path("pinned_flag").asInt() == 1) label = "置顶";
            items.add(new NewsItem(text(row,"id"), text(row,"title"), text(row,"propagation_chain"),
                    time(text(row,"source_created_at")), link(row,"url"), null, "",
                    label, row.path("important_flag").asInt() == 1, images.register(text(row, "cover"))));
        }
        return new NewsPage(items, data.path("has_more").asBoolean() ? text(data,"next_cursor") : null, false);
    }

    /**
     * 按天查询异动，筛选 A 股后按时间倒序排列。
     * 上游仅提供截断标记，结果不支持游标翻页。
     */
    private NewsPage moves(Query q) {
        var params = new HashMap<String,String>();
        params.put("begin_date", q.date);
        params.put("end_date", q.date);
        if (!q.stock.isEmpty()) params.put("thscode", q.stock);
        var data = client.news(MOVES, params);
        var items = new ArrayList<NewsItem>();
        for (var row : rows(data)) {
            // 全市场响应也有港股、期货等类别，只展示 A 股。
            if (!"A_SHARES".equals(text(row,"domain"))) continue;
            var url = link(row,"link_url");
            var ticker = TICKER.matcher(url);
            var words = new ArrayList<String>();
            for (var word : row.path("key_word_list")) {
                if (!word.asString("").isBlank() && words.size() < 3) words.add(word.asString());
            }
            var title = (ticker.find() ? ticker.group(1) + "  " : "") +
                    (words.isEmpty() ? "个股异动解读" : String.join(" · ", words));
            items.add(new NewsItem(text(row,"analysis_id"), title, text(row,"analysis_content"),
                    row.path("create_time").asLong(0), url, null, "", text(row,"tag_name"), false, ""));
        }
        items.sort(Comparator.comparing(NewsItem::time).reversed());
        return new NewsPage(items, null, data.path("was_truncated").asBoolean(false));
    }

    /**
     * 使用列表项的 detailId 加载详情。
     *
     * @param kind article 查询快讯原文，notice 查询个股正式公告的解读
     * @param id 快讯使用原文路径中提取的 encoded_seq，正式公告使用公告自身的 seq
     * @return 文章正文或公告解读。上游未提供解读时，公告内容可为空字符串
     */
    NewsDetail detail(String kind, String id) {
        if (!id.matches("[a-zA-Z0-9_.~+=-]{1,160}") || id.equals(".") || id.equals("..")) throw invalid();
        // 文章和公告各有自己的标识空间。写入缓存前还需核对上游回传的标识，避免详情串文。
        return details.get(kind + ":" + id, key -> {
            if ("article".equals(kind)) {
                var data = client.news(ARTICLE, Map.of("encoded_seq", id, "client_type", "WEB"));
                if (!id.equals(text(data,"encoded_seq"))) throw FuyaoFailure.unavailable();
                return new NewsDetail(text(data,"title"), text(data,"source"), text(data,"content"));
            }
            if (!"notice".equals(kind)) throw invalid();
            var data = client.news(NOTICE, Map.of("seq", id));
            if (!id.equals(text(data,"seq"))) throw FuyaoFailure.unavailable();
            // 普通公告与月报的解读结构不同，按摘要、月报概述、分项解读的顺序合并可用内容。
            var parts = new ArrayList<String>();
            for (var item : data.path("summary").path("items"))
                parts.add(text(item,"title") + "\n" + text(item,"content"));
            var monthly = data.path("monthly_report_interpretation");
            if (!text(monthly,"summary_html").isBlank()) parts.add(text(monthly,"summary_html"));
            for (var item : monthly.path("findings"))
                for (var block : item.path("blocks"))
                    parts.add(text(block,"sub_title") + "\n" + text(block,"content_html"));
            return new NewsDetail(text(data,"title"), "同花顺公告解读", String.join("\n\n", parts));
        });
    }
}
