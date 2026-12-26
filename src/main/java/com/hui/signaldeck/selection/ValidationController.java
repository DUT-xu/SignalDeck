package com.hui.signaldeck.selection;

import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.common.*;
import com.hui.signaldeck.exception.*;
import com.hui.signaldeck.mapper.ValidationMapper;
import com.hui.signaldeck.selection.StrategyValidation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import java.time.LocalDate;
import java.util.List;

/** 只读查询，按信号日筛选。查询不会生成榜单或触发任何外部接口调用。 */
@RestController
@RequestMapping("/selection/validation")
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class ValidationController {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ValidationMapper db;

    public ValidationController(ValidationMapper db) { this.db=db; }

    public record Summary(int horizon,Comparison comparison,List<DayStats> batches,List<ValidationMapper.Tracked> tracked) {}
    public record Detail(Batch batch,int horizon,Window window) {}

    private void validate(String board,int horizon) {
        if (!board.matches("[0-9]{6}[.]TI") || !StrategyValidation.WINDOWS.contains(horizon))
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
    }

    @AuthCheck
    @GetMapping("/statistics")
    public BaseResponse<Summary> statistics(@RequestParam(defaultValue="") String board,
            @RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="20") int horizon) {
        if (!board.isEmpty()) validate(board,horizon);
        if (!StrategyValidation.WINDOWS.contains(horizon) || from.isAfter(to) || to.isAfter(from.plusYears(1)))
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        var days = db.statistics(board,from,to,horizon).stream().map(row -> JSON.readValue(row,DayStats.class)).toList();
        return ResultUtils.success(new Summary(horizon,StrategyValidation.compare(days),days,db.tracked(board,from,to)));
    }

    @AuthCheck
    @GetMapping("/batches/{board}/{day}")
    public BaseResponse<Detail> batch(@PathVariable String board,@PathVariable LocalDate day,
                                     @RequestParam(defaultValue="20") int horizon) {
        validate(board,horizon);
        String raw = db.frozen(board,day);
        if (raw==null) throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        var batch = JSON.readValue(raw,Batch.class);
        String result = db.performance(batch.id(),horizon);
        return ResultUtils.success(new Detail(batch,horizon,result==null ? null : JSON.readValue(result,Window.class)));
    }
}
