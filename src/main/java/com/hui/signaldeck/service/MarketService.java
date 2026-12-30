package com.hui.signaldeck.service;

import com.hui.signaldeck.model.vo.market.MarketViews.*;
import java.util.List;
import java.util.Map;

/** 面向网站的 A 股行情契约。标的以带交易所后缀的完整代码标识，日期按上海时区解释。 */
public interface MarketService {
    /** 快讯用 cursor 和 since 增量刷新，异动按上海日期查询。仅公告和异动支持按个股筛选。 */
    NewsPage news(String channel, String cursor, String since, String date, String code);
    /** id 取自列表项的 detailId。全市场公告快讯使用 article，个股正式公告使用 notice。 */
    NewsDetail newsDetail(String kind, String id);
    /** 按已登记的文件名读取专题缩略图。featured 选择头图尺寸，返回 null 时前端可尝试原图。 */
    byte[] newsCover(String file, boolean featured);
    /** 上海当日是否在交易日历中，不判断盘中时段。 */
    boolean isTradingDay();
    /** 按首页三组指数顺序返回可用快照，附最近最多 30 个已完成交易日的收盘价。 */
    Quotes overview();
    IndexBoard constituents(String code);
    /** 按全类别的可用报价排名，分页后只取本页走势。 */
    SectorPage sectors(String tag, String sort, String order, int page, int size);
    /** 提供整个分类的可用板块，由前端按成交额选取热力图范围。 */
    SectorMap sectorMap(String tag);
    /** 从指定分类的快照中查找板块，避免将同名板块或其他分类的代码混入详情。 */
    Quote sectorDetail(String tag, String code);
    /** 按名称或代码查询候选标的。相同六位代码可能对应不同交易所的个股和指数。 */
    List<Instrument> search(String q, int limit);
    /** 旧自选批量导入复用全市场目录，避免逐个搜索。 */
    boolean supportsWatchlist(List<String> codes);
    /** 接收英文逗号分隔的 1 至 20 个代码，去重后保持首次出现的顺序，缺失项单独返回。 */
    Quotes quotes(String codes);
    /** 仅支持个股。市盈率和市净率可以分别缺失，缺失值不能按零计算。 */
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
