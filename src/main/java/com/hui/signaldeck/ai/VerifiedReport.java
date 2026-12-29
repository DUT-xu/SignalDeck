package com.hui.signaldeck.ai;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 每次技术分析独占一个缓冲区。只在完整标题边界提交前节，绝不在中断时冲刷尾部。 */
@lombok.extern.slf4j.Slf4j
final class VerifiedReport {
    enum Result { ACCEPTED, BLOCKED, UNVERIFIED, INCOMPLETE, UNSUPPORTED }
    private static final List<String> HEADINGS = List.of("【核心判断】","【趋势与动能】","【量价与关键区间】","【观察建议】","【风险与局限】");
    private final AnalysisPolicy policy;
    private final Map<String,FactCheck> periods;
    private final Consumer<String> publish;
    private final StringBuilder pending = new StringBuilder();
    private final StringBuilder audited = new StringBuilder();
    private int next;
    private int length;

    VerifiedReport(AnalysisPolicy policy, Map<String,FactCheck> periods, Consumer<String> publish) {
        this.policy = policy;
        this.periods = periods;
        this.publish = publish;
    }

    String fallback() {
        String notice = next == 0 ? "AI 报告未通过数据核验。" : "已保留通过核验的章节，后续内容未展示。";
        String summary = FactCheck.summary(periods);
        return notice + (policy.blocked(summary) ? "请参照已加载的行情图表。" : summary);
    }

    Result accept(String part, boolean end) {
        if (part.length() > 6000 - length) return Result.BLOCKED;
        length += part.length();
        pending.append(part);
        if (end && next == 0 && pending.toString().strip().matches("请围绕该股票的技术面提问[。！!]?"))
            return Result.UNSUPPORTED;
        while (next < HEADINGS.size()) {
            int first = pending.indexOf("【");
            int boundary = first < 0 ? -1 : pending.indexOf("【",first+1);
            if (boundary < 0 && !end) return Result.ACCEPTED;
            if (boundary >= 0) {
                int close = pending.indexOf("】",boundary);
                if (close < 0) return end ? Result.INCOMPLETE : Result.ACCEPTED;
                if (next+1 == HEADINGS.size() || !pending.substring(boundary,close+1).equals(HEADINGS.get(next+1)))
                    return Result.INCOMPLETE;
            } else if (next+1 != HEADINGS.size()) return Result.INCOMPLETE;
            int cut = boundary < 0 ? pending.length() : boundary;
            String section = pending.substring(0,cut).strip();
            String heading = HEADINGS.get(next);
            if (!section.startsWith(heading)) return Result.INCOMPLETE;
            String body = section.substring(heading.length()).strip();
            if (body.isBlank() || body.contains("】")) return Result.INCOMPLETE;
            audited.append(body);
            if (policy.blocked(audited.toString()) || !policy.permits(ContentReviewer.Stage.TECHNICAL_SECTION,section))
                return Result.BLOCKED;
            var reason = FactCheck.rejection(body,periods);
            if (reason != null) {
                log.warn("AI report rejected operation=TECHNICAL section={} reason={}",heading,reason);
                return Result.UNVERIFIED;
            }
            publish.accept(section + "\n\n");
            pending.delete(0,cut);
            next++;
        }
        return Result.ACCEPTED;
    }
}
