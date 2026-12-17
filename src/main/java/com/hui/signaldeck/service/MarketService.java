package com.hui.signaldeck.service;

import com.hui.signaldeck.model.vo.market.MarketViews.*;
import java.util.List;

/** 面向网站的 A 股行情契约。标的以带交易所后缀的完整代码标识，日期按上海时区解释。 */
public interface MarketService {
    /** 按上证、深证、创业板的顺序返回可用快照，附最近最多 20 个已完成交易日的收盘价。 */
    Quotes overview();
    /** 按名称或代码查询候选标的。相同六位代码可能对应不同交易所的个股和指数。 */
    List<Instrument> search(String q, int limit);
    /** 接收英文逗号分隔的 1 至 20 个代码，去重后保持首次出现的顺序，缺失项单独返回。 */
    Quotes quotes(String codes);
    /**
     * 查询日、周、月 K 线，起止日期均包含在内，格式为 yyyy-MM-dd。
     *
     * @param interval 1d、1w 或 1mo
     * @param adjust 个股可选 forward（默认前复权）、backward 或 none，指数必须传 null
     */
    History bars(String code, String interval, String from, String to, String adjust);
}
