package com.hui.signaldeck.controller;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.common.BaseResponse;
import com.hui.signaldeck.common.ResultUtils;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.exception.ErrorCode;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.model.vo.market.MarketViews.*;
import com.hui.signaldeck.service.MarketService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PreDestroy;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** 行情只读入口。各方法先由 @AuthCheck 校验登录态，再按用户限频并访问共享行情缓存。 */
@RestController
@RequestMapping("/market")
@Tag(name = "A 股行情")
public class MarketController {
    private final MarketService market;
    private final Cache<Long, AtomicInteger> counts = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(Duration.ofMinutes(1)).build();
    // SynchronousQueue 不积压查询。工作线程全部繁忙时立即返回，避免排队后才拿到过时行情。
    private final ExecutorService workers = new ThreadPoolExecutor(0, 8, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>());

    public MarketController(MarketService market) {
        this.market = market;
    }

    @AuthCheck
    @Operation(summary = "资讯中心", description = "channel 取 flash、moves、notices、topics。cursor 为分页游标。"
            + "快讯增量使用最新一条的 seq 作为 cursor，并传该条毫秒时间 since。异动支持 date，异动和公告支持 code。")
    @GetMapping("/news")
    public BaseResponse<NewsPage> news(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "flash") String channel,
            @RequestParam(defaultValue = "") String cursor,
            @RequestParam(defaultValue = "") String since,
            @RequestParam(defaultValue = "") String date,
            @RequestParam(defaultValue = "") String code) {
        return execute(user, () -> market.news(channel, cursor, since, date, code));
    }

    @AuthCheck
    @Operation(summary = "专题配图，仅支持专题列表中出现过的封面文件名")
    @GetMapping("/news/cover")
    public ResponseEntity<byte[]> newsCover(@RequestParam String file,
                                             @RequestParam(defaultValue = "false") boolean featured) {
        byte[] image = market.newsCover(file, featured);
        if (image == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(12)).cachePrivate()).body(image);
    }

    @AuthCheck
    @Operation(summary = "快讯正文或公告解读", description = "kind 取 article 或 notice，id 为列表中的 detailId。")
    @GetMapping("/news/detail")
    public BaseResponse<NewsDetail> newsDetail(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "article") String kind,
            @RequestParam(defaultValue = "") String id) {
        return execute(user, () -> market.newsDetail(kind, id));
    }

    @AuthCheck
    @Operation(summary = "上海当天是否为交易日，午休及盘后仍按当天日历返回")
    @GetMapping("/trading-day")
    public BaseResponse<Boolean> tradingDay(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user) {
        return execute(user, market::isTradingDay);
    }

    @AuthCheck
    @Operation(summary = "十个市场指数快照与最近 30 个已完成交易日的收盘价")
    @GetMapping("/overview")
    public BaseResponse<Quotes> overview(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user) {
        return execute(user, market::overview);
    }

    @AuthCheck
    @Operation(summary = "规模和特色指数成分股成交额、涨幅和跌幅前十")
    @GetMapping("/constituents")
    public BaseResponse<IndexBoard> constituents(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String code) {
        return execute(user, () -> market.constituents(code));
    }

    @AuthCheck
    @Operation(summary = "行业、概念板块排行与近 20 日走势", description = "tag 为 industry 或 cn_concept，"
            + "sort 为 changePct 或 turnover，order 为 desc 或 asc。page 从 1 开始，size 为 1 至 10。")
    @GetMapping("/sectors")
    public BaseResponse<SectorPage> sectors(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "industry") String tag,
            @RequestParam(defaultValue = "changePct") String sort,
            @RequestParam(defaultValue = "desc") String order,
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "10") String size) {
        return execute(user, () -> {
            if (!page.matches("[1-9][0-9]{0,5}") || !size.matches("[1-9]|10"))
                throw new BusinessException(ErrorCode.PARAMS_ERROR);
            return market.sectors(tag, sort, order, Integer.parseInt(page), Integer.parseInt(size));
        });
    }

    @AuthCheck
    @Operation(summary = "板块热力图", description = "按 industry 或 cn_concept 返回全部可用快照，不查询走势。")
    @GetMapping("/sectors/heatmap")
    public BaseResponse<SectorMap> sectorMap(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "industry") String tag) {
        return execute(user, () -> market.sectorMap(tag));
    }

    @AuthCheck
    @Operation(summary = "板块详情", description = "按所属分类与完整板块代码查询，例如 industry、881101.TI。")
    @GetMapping("/sectors/detail")
    public BaseResponse<Quote> sectorDetail(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "industry") String tag,
            @RequestParam(defaultValue = "") String code) {
        return execute(user, () -> market.sectorDetail(tag, code));
    }

    @AuthCheck
    @Operation(summary = "按名称或代码搜索 A 股及十个市场指数", description = "limit 范围 1 至 20，默认 10。")
    @GetMapping("/search")
    public BaseResponse<List<Instrument>> search(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "10") String limit) {
        return execute(user, () -> {
            if (!limit.matches("[0-9]{1,2}")) throw new BusinessException(ErrorCode.PARAMS_ERROR);
            return market.search(q, Integer.parseInt(limit));
        });
    }

    @AuthCheck
    @Operation(summary = "批量查询自选股所属行业", description = "codes 为 1 至 20 个完整个股代码，英文逗号分隔。")
    @GetMapping("/industries")
    public BaseResponse<Map<String, List<String>>> industries(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String codes) {
        return execute(user, () -> market.industries(codes));
    }

    @AuthCheck
    @Operation(summary = "个股最新估值，市盈率 TTM 和市净率 MRQ 可能为空")
    @GetMapping("/valuation")
    public BaseResponse<Valuation> valuation(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String code) {
        return execute(user, () -> market.valuation(code));
    }

    @AuthCheck
    @Operation(summary = "批量行情快照", description = "以英文逗号分隔最多 20 个完整代码，例如 000001.SH,000001.SZ。")
    @GetMapping("/quotes")
    public BaseResponse<Quotes> quotes(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String codes) {
        return execute(user, () -> market.quotes(codes));
    }

    @AuthCheck
    @Operation(summary = "日、周、月 K 线", description = "日期格式 yyyy-MM-dd，周期 1d、1w、1mo。"
            + "个股可选 forward、none、backward，十个市场指数与行业、概念指数（.TI）请省略 adjust。")
    @GetMapping("/bars")
    public BaseResponse<History> bars(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @RequestParam(defaultValue = "") String code,
            @RequestParam(defaultValue = "1d") String interval,
            @RequestParam(defaultValue = "") String from,
            @RequestParam(defaultValue = "") String to,
            @RequestParam(required = false) String adjust) {
        return execute(user, () -> market.bars(code, interval, from, to, adjust));
    }

    /**
     * 同一用户的行情查询共用一个计数器，从首次请求开始计时一分钟。
     * 8 秒是整次行情查询的等待上限，包含缓存等待及多次上游调用。
     * 工作线程只处理行情数据，登录校验和用户标识读取留在请求线程。
     */
    private <T> BaseResponse<T> execute(User user, Supplier<T> action) {
        if (user == null || user.getId() == null) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        if (counts.get(user.getId(), id -> new AtomicInteger()).incrementAndGet() > 60)
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "查询过于频繁，请稍后重试。");
        Future<T> task;
        try {
            task = workers.submit(action::get);
        } catch (RejectedExecutionException ex) {
            throw FuyaoFailure.unavailable();
        }
        try {
            return ResultUtils.success(task.get(8, TimeUnit.SECONDS));
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof BusinessException business) throw business;
            throw FuyaoFailure.unavailable();
        } catch (InterruptedException ex) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw FuyaoFailure.unavailable();
        } catch (TimeoutException ex) {
            task.cancel(true);
            throw FuyaoFailure.unavailable();
        }
    }

    @PreDestroy
    void close() {
        workers.shutdownNow();
    }
}
