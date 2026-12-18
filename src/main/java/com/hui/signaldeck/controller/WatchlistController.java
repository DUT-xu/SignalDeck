package com.hui.signaldeck.controller;

import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.common.BaseResponse;
import com.hui.signaldeck.common.ResultUtils;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.service.impl.WatchlistService;
import com.hui.signaldeck.service.impl.WatchlistService.Change;
import com.hui.signaldeck.service.impl.WatchlistService.View;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/watchlist")
@Tag(name = "我的自选股")
public class WatchlistController {
    private final WatchlistService watchlist;

    public WatchlistController(WatchlistService watchlist) {
        this.watchlist = watchlist;
    }

    @AuthCheck
    @GetMapping
    @Operation(summary = "按置顶及自定义顺序读取当前账号的自选股")
    public BaseResponse<View> list(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user) {
        return ResultUtils.success(watchlist.list(user.getId()));
    }

    @AuthCheck
    @PostMapping("/{action:add|remove|edit|sort|import}")
    @Operation(summary = "更新自选股", description = "传入读取列表时的 version。add/remove 使用 thscode，"
            + "edit 使用 thscode、pinned 和 remark，sort 使用完整 codes，import 仅首次导入浏览器 codes。")
    public BaseResponse<View> change(
            @Parameter(hidden = true) @SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
            @PathVariable String action, @RequestBody Change change) {
        return ResultUtils.success(watchlist.change(user.getId(), action, change));
    }
}
