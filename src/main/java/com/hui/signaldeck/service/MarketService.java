package com.hui.signaldeck.service;

import com.hui.signaldeck.model.vo.market.MarketViews.*;
import java.util.List;
import java.util.Map;

/** 面向网站的 A 股行情契约。标的以带交易所后缀的完整代码标识，日期按上海时区解释。 */
public interface MarketService {
    NewsPage news(String channel, String cursor, String since, String date, String code);
    NewsDetail newsDetail(String kind, String id);
    byte[] newsCover(String file, boolean featured);
    /** 上海当日是否在交易日历中，不判断盘中时段。 */
    boolean isTradingDay();
    /** 按首页三组指数顺序返回可用快照，附最近最多 30 个已完成交易日的收盘价。 */
    Quotes overview();
    /** 按全类别的可用报价排名，分页后只取本页走势。 */
    SectorPage sectors(String tag, String sort, String order, int page, int size);
    SectorMap sectorMap(String tag);
    Quote sectorDetail(String tag, String code);
    /** 按名称或代码查询候选标的。相同六位代码可能对应不同交易所的个股和指数。 */
    List<Instrument> search(String q, int limit);
    /** 旧自选批量导入复用全市场目录，避免逐个搜索。 */
    boolean supportsWatchlist(List<String> codes);
    /** 接收英文逗号分隔的 1 至 20 个代码，去重后保持首次出现的顺序，缺失项单独返回。 */
    Quotes quotes(String codes);
    Valuation valuation(String code);
    /** 按完整个股代码返回行业名称，空列表表示暂无归属。 */
    Map<String, List<String>> industries(String codes);
    /**
     * 查询日、周、月 K 线，起止日期均包含在内，格式为 yyyy-MM-dd。
     *
     * @param interval 1d、1w 或 1mo
     * @param adjust 个股可选 forward（默认前复权）、backward 或 none，指数必须传 null
     */
    History bars(String code, String interval, String from, String to, String adjust);
}
