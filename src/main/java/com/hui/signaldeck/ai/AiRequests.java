package com.hui.signaldeck.ai;

import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.Set;

/** 仅作用于生成接口。即使没有 Content-Length，也只读取上限加一字节。 */
final class AiRequests {
    private static final int LIMIT = 4096;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    static <T> T read(HttpServletRequest request, Class<T> type) {
        if (request.getContentLengthLong() > LIMIT) return null;
        var allowed = type == AnalysisController.Question.class
                ? Set.of("code","focus","question") : Set.of("runId","code","combined");
        try {
            byte[] bytes = request.getInputStream().readNBytes(LIMIT + 1);
            if (bytes.length > LIMIT) return null;
            var node = JSON.readTree(bytes);
            if (!node.isObject() || !allowed.containsAll(node.propertyNames())) return null;
            for (String key : node.propertyNames()) {
                var value = node.get(key);
                if ("question".equals(key) && value.isNull()) continue;
                if ("combined".equals(key) ? !value.isBoolean() : !value.isString()) return null;
            }
            return JSON.treeToValue(node,type);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    static boolean validCode(String code) {
        return code != null && code.matches("[0-9]{6}\\.(SH|SZ|BJ)");
    }

    private AiRequests() {}
}
