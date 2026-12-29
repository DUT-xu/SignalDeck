package com.hui.signaldeck.ai;

import com.hui.signaldeck.security.RequestGate;
import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.common.*;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.selection.CombinedSelection;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.service.impl.IndustrySelection;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import lombok.extern.slf4j.Slf4j;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/selection")
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class SelectionController {
    public record Request(String runId,String code,Boolean combined) {}
    private final CombinedSelection combined;
    private static final String PROMPT = "v3";
    private final IndustrySelection selection;
    private final AnalysisController analysis;
    private final SelectionMapper db;

    public SelectionController(IndustrySelection selection, AnalysisController analysis, SelectionMapper db, CombinedSelection combined) {
        this.combined = combined;
        this.selection = selection;
        this.analysis = analysis;
        this.db = db;
    }

    @AuthCheck
    @GetMapping("/boards")
    public BaseResponse<Map<String,String>> boards() { return ResultUtils.success(selection.boards()); }

    @AuthCheck
    @GetMapping("/boards/{code}")
    public BaseResponse<IndustrySelection.View> board(@PathVariable String code,
            @SessionAttribute(value=UserConstant.USER_LOGIN_STATE,required=false) User user) {
        return ResultUtils.success(selection.read(code,user.getId()));
    }

    @AuthCheck
    @GetMapping("/boards/{board}/combined/{id}")
    public BaseResponse<CombinedSelection.View> combined(@PathVariable String board,@PathVariable String id) {
        return ResultUtils.success(combined.view(board,id,null));
    }

    @AuthCheck
    @PostMapping("/boards/{board}/combined/{id}")
    public BaseResponse<CombinedSelection.View> generate(@PathVariable String board,@PathVariable String id,
            @SessionAttribute(value=UserConstant.USER_LOGIN_STATE,required=false) User user) {
        return ResultUtils.success(combined.view(board,id,user.getId()));
    }

    @AuthCheck
    @GetMapping("/runs/{id}/stocks/{code}")
    public BaseResponse<IndustrySelection.Detail> detail(@PathVariable String id, @PathVariable String code,
            @RequestParam(defaultValue="false") boolean combined) {
        return ResultUtils.success(combined ? selection.withCandles(this.combined.evidence(id,code).detail()) : selection.detail(id,code));
    }

    @AuthCheck
    @PostMapping(value="/explain",consumes=MediaType.APPLICATION_JSON_VALUE,produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequestGate.Guard(RequestGate.Route.AI)
    public SseEmitter explain(jakarta.servlet.http.HttpServletRequest http,
            @SessionAttribute(value=UserConstant.USER_LOGIN_STATE,required=false) User user) {
        var request = AiRequests.read(http,Request.class);
        var kind = request != null && Boolean.TRUE.equals(request.combined()) ? AiLedger.Kind.FINANCE : AiLedger.Kind.SELECTION;
        if (request == null || !AiRequests.validCode(request.code()) || request.runId() == null
                || !request.runId().matches("[a-zA-Z0-9_-]{1,64}") || user == null || user.getId() == null) {
            InputFailure.INVALID_REQUEST.record(kind,InputFailure.Stage.REQUEST);
            return AnalysisController.reject(new SseEmitter(), "请求无效，请重新选择候选股票。");
        }
        var evidence = Boolean.TRUE.equals(request.combined()) ? combined.evidence(request.runId(),request.code()) : null;
        var detail = evidence == null ? selection.detail(request.runId(),request.code()) : evidence.detail();
        String version = evidence == null ? PROMPT : "finance-v3-p1";
        String id = detail.runId(), code = detail.stock().code();
        if (!request.runId().equals(id) || !request.code().equals(code)
                || !SelectionNarrative.validDate(detail.date()) || (evidence != null && !SelectionNarrative.valid(evidence))) {
            InputFailure.INVALID_FACTS.record(kind,InputFailure.Stage.FACTS);
            return AnalysisController.reject(new SseEmitter(), "候选数据不完整，请刷新后重试。");
        }
        // 只发送冻结的指标，不接收自由提示，不发送自选、账户或 K 线明细。
        String cached = null;
        try { cached = db.cached(id,code,version); }
        catch (RuntimeException ex) { log.warn("选股解读缓存读取失败 operation={}",kind); }
        String previous = cached;
        return analysis.explain(user.getId(),id+code+version,
                evidence == null ? SelectionNarrative.from(detail) : SelectionNarrative.from(evidence),cached,
                value -> {
                    if (previous == null) db.saveText(id,code,version,value);
                    else db.replaceRejected(id,code,version,previous,value);
                });
    }
}
