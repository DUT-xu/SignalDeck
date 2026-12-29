package com.hui.signaldeck.integration.fuyao;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.exception.ErrorCode;

/** 将同花顺业务码转换为本站错误码和用户提示，避免把上游错误详情直接返回浏览器。 */
public final class FuyaoFailure extends BusinessException {
    private final int upstreamCode;
    private final boolean serviceFailure;

    public FuyaoFailure(int code) {
        this(code, code >= 5001 && code <= 5003);
    }

    private FuyaoFailure(int code, boolean serviceFailure) {
        super(code == 3001 || code == 3004 ? ErrorCode.NOT_FOUND_ERROR : ErrorCode.OPERATION_ERROR,
              switch (code) {
                  case 3001, 3004 -> "标的不存在或暂不支持";
                  case 3002 -> "行情数据尚未就绪";
                  default -> "行情暂时不可用，请稍后重试。";
              });
        this.upstreamCode = code;
        this.serviceFailure = serviceFailure;
    }

    /** 仅限流和暂时性服务故障允许使用旧快照，鉴权失败或标的无效时禁止回退。 */
    public boolean canUseStale() {
        return upstreamCode == 4001 || (upstreamCode >= 5001 && upstreamCode <= 5003);
    }

    // 4001 由供应商冷却机制处理，不计作可用性故障。
    boolean serviceFailure() {
        return serviceFailure;
    }

    // 普通 HTTP 4xx 保留原有错误和快照回退语义，不因单个请求被拒绝而熔断整个资源。
    static FuyaoFailure requestRejected() {
        return new FuyaoFailure(5003, false);
    }

    public static FuyaoFailure unavailable() {
        return new FuyaoFailure(5003);
    }
}
