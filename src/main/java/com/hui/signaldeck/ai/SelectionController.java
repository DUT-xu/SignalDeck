package com.hui.signaldeck.ai;

import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.common.*;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.mapper.SelectionMapper;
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
    public record Request(String runId,String code) {}
    private static final String PROMPT = "v2";
    private final IndustrySelection selection;
    private final AnalysisController analysis;
    private final SelectionMapper db;

    public SelectionController(IndustrySelection selection, AnalysisController analysis, SelectionMapper db) {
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
    @GetMapping("/runs/{id}/stocks/{code}")
    public BaseResponse<IndustrySelection.Detail> detail(@PathVariable String id, @PathVariable String code) {
        return ResultUtils.success(selection.detail(id,code));
    }

    @AuthCheck
    @PostMapping(value="/explain",consumes=MediaType.APPLICATION_JSON_VALUE,produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter explain(@RequestBody Request request,
            @SessionAttribute(value=UserConstant.USER_LOGIN_STATE,required=false) User user) {
        var detail = selection.detail(request.runId(),request.code());
        String id = detail.runId(), code = detail.stock().code();
        // 只发送冻结的指标，不接收自由提示，不发送自选、账户或 K 线明细。
        String cached = null;
        try { cached = db.cached(id,code,PROMPT); }
        catch (RuntimeException ex) { log.warn("选股解读缓存读取失败 run={} code={} type={}",id,code,ex.getClass().getSimpleName()); }
        return analysis.explain(user.getId(),id+code,SelectionNarrative.from(detail),cached,
                value -> db.saveText(id,code,PROMPT,value));
    }
}
