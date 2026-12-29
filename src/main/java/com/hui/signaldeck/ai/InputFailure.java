package com.hui.signaldeck.ai;

import lombok.extern.slf4j.Slf4j;

/** 只允许固定分类进入审核日志，不接受输入原文、标识、命中片段或异常。 */
@Slf4j
enum InputFailure {
    INVALID_REQUEST, UNSUPPORTED_PROMPT, INVALID_FACTS, INPUT_TOO_LARGE,
    PRIVATE_DATA, SENSITIVE_WORD, UNSAFE_CONTENT, REVIEWER_DENIED, REVIEWER_ERROR;

    enum Stage { REQUEST, PRESET, FACTS, DISPATCH }

    void record(AiLedger.Kind operation, Stage stage) {
        log.warn("AI input rejected operation={} stage={} reason={}", operation, stage, this);
    }
}
