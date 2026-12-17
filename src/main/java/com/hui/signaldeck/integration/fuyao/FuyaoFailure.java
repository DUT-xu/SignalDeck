package com.hui.signaldeck.integration.fuyao;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.exception.ErrorCode;

/** 将同花顺业务码转换为本站错误码和用户提示，避免把上游错误详情直接返回浏览器。 */
public final class FuyaoFailure extends BusinessException {
    private final int upstreamCode;

    public FuyaoFailure(int code) {
        super(code == 3001 || code == 3004 ? ErrorCode.NOT_FOUND_ERROR : ErrorCode.OPERATION_ERROR,
              switch (code) {
                  case 3001, 3004 -> "标的不存在或暂不支持";
                  case 3002 -> "行情数据尚未就绪";
                  default -> "行情暂时不可用，请稍后重试。";
              });
        this.upstreamCode = code;
    }

    /** 仅限流和暂时性服务故障允许使用旧快照，鉴权失败或标的无效时禁止回退。 */
    public boolean canUseStale() {
        return upstreamCode == 4001 || upstreamCode >= 5001 && upstreamCode <= 5003;
    }

    public static FuyaoFailure unavailable() {
        return new FuyaoFailure(5003);
    }
}
