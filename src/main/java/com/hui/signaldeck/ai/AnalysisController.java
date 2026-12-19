package com.hui.signaldeck.ai;

import com.hui.signaldeck.annotation.AuthCheck;
import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.model.entity.User;
import dev.langchain4j.model.chat.response.StreamingHandle;
import dev.langchain4j.model.output.FinishReason;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;

@RestController
@RequestMapping("/ai")
public class AnalysisController {
    // 保留旧字段用于识别并拒绝旧客户端的自由输入，不将其传给模型。
    public record Question(String code, String focus, String question) {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final MediaType UTF8_TEXT = MediaType.parseMediaType("text/plain;charset=UTF-8");
    private final TechnicalFacts facts;
    private final TechnicalAgent agent;
    private final AnalysisPolicy policy;
    private final ExecutorService workers;
    private final int timeout;

    public AnalysisController(TechnicalFacts facts,
            @Value("${ai.deepseek.enabled:false}") boolean enabled,
            @Value("${ai.deepseek.api-key:}") String key,
            @Value("${ai.deepseek.base-url:https://api.deepseek.com}") String url,
            @Value("${ai.deepseek.model:deepseek-flash}") String model,
            @Value("${ai.deepseek.max-tokens:1400}") int tokens,
            @Value("${ai.deepseek.timeout-seconds:90}") int timeout,
            @Value("${ai.deepseek.per-minute:3}") int perMinute,
            @Value("${ai.deepseek.per-day:30}") int perDay,
            @Value("${ai.deepseek.global-per-day:500}") int global,
            @Value("${ai.deepseek.concurrency:4}") int concurrency,
            @Value("${ai.deepseek.sensitive-words:}") String words) {
        this.facts = facts;
        this.timeout = timeout;
        this.agent = enabled && !key.isBlank() ? TechnicalAgent.create(url, key, model, tokens, timeout) : null;
        this.policy = new AnalysisPolicy(words, perMinute, perDay, global, concurrency);
        workers = new ThreadPoolExecutor(0, concurrency, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
    }

    @PreDestroy
    void close() { workers.shutdownNow(); }

    @AuthCheck
    @PostMapping(value = "/technical", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyze(@SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
                              @RequestBody Question request) {
        var stream = new SseEmitter(timeout * 1000L);
        if (user == null || user.getId() == null) return reject(stream, "请重新登录。");
        if (request.code() == null || !request.code().matches("[0-9]{6}\\.(SH|SZ|BJ)"))
            return reject(stream, "请选择有效的 A 股股票。");
        String question = TechnicalAgent.promptFor(request.focus());
        if (request.question() != null || question == null)
            return reject(stream, "unsupported", "请从预设的技术分析方向中选择。");
        if (policy.blocked(question)) return reject(stream, "该分析方向暂不可用，请选择其他方向。");
        if (agent == null) return reject(stream, "技术分析服务暂未启用，请联系管理员。");
        long id = user.getId();
        if (!policy.acquire(id, System.currentTimeMillis()))
            return reject(stream, "请求较多或已达到分析额度，请稍后再试。");
        var session = new Session(id, stream);
        stream.onCompletion(session::cancel);
        stream.onTimeout(session::cancel);
        stream.onError(error -> session.cancel());
        try {
            session.task = workers.submit(() -> session.start(request.code(), question));
        } catch (RejectedExecutionException e) {
            session.finish("failure", "服务繁忙，请稍后再试。");
        }
        return stream;
    }

    private static SseEmitter reject(SseEmitter stream, String message) {
        return reject(stream, "failure", message);
    }

    private static SseEmitter reject(SseEmitter stream, String event, String message) {
        try {
            stream.send(SseEmitter.event().name(event).data(message.getBytes(StandardCharsets.UTF_8), UTF8_TEXT));
            stream.complete();
        } catch (IOException e) {
            stream.completeWithError(e);
        }
        return stream;
    }

    /** 模型回调与 Servlet 超时/断连可能并发，结束、释放额度与取消上游均由同一个会话管理。 */
    private final class Session {
        final long id;
        final SseEmitter stream;
        final AnalysisPolicy.Filter filter = policy.new Filter();
        volatile Future<?> task;
        StreamingHandle handle;
        volatile boolean closed;
        boolean received;

        Session(long id, SseEmitter stream) { this.id = id; this.stream = stream; }

        void start(String code, String question) {
            try {
                send("status", "正在核对行情和计算指标…");
                if (closed) return;
                var report = facts.collect(code);
                // 原始行情仅供页面绘图，不拼进模型输入。
                String data = JSON.writeValueAsString(report.summary());
                if (closed) return;
                send("facts", data);
                send("charts", JSON.writeValueAsString(report.charts()));
                if (closed) return;
                agent.analyze("服务端数据：" + data + "\n用户关注点：" + question)
                        .onPartialResponseWithContext((part, ctx) -> partial(part.text(), ctx.streamingHandle()))
                        .onCompleteResponse(response -> {
                            if (received && response.finishReason() == FinishReason.STOP) finish("done", "完成");
                            else finish("failure", "本次分析未完整生成，请稍后重试。");
                        })
                        .onError(error -> finish("failure", "模型暂时不可用，请稍后重试。"))
                        .start();
            } catch (RuntimeException e) {
                finish("failure", "暂时无法生成分析，请确认标的及行情数据后重试。");
            }
        }

        synchronized void partial(String text, StreamingHandle upstream) {
            if (closed) { upstream.cancel(); return; }
            handle = upstream;
            received |= !text.isBlank();
            try {
                String safe = filter.accept(text, false);
                if (!safe.isEmpty()) send("delta", JSON.writeValueAsString(safe));
            } catch (IllegalArgumentException blocked) {
                finish("failure", "输出未通过内容检查，本次分析已停止。");
            }
        }

        synchronized void send(String event, String data) {
            if (closed) return;
            try {
                stream.send(SseEmitter.event().name(event).data(data.getBytes(StandardCharsets.UTF_8), UTF8_TEXT));
            } catch (IOException | IllegalStateException e) {
                cancel();
            }
        }

        synchronized void finish(String event, String message) {
            if (closed) return;
            if ("done".equals(event)) {
                String tail = filter.accept("", true);
                if (!tail.isEmpty()) send("delta", JSON.writeValueAsString(tail));
            }
            send(event, message);
            if (closed) return;
            closed = true;
            policy.release(id);
            stream.complete();
            if (!"done".equals(event) && handle != null) handle.cancel();
        }

        synchronized void cancel() {
            if (closed) return;
            closed = true;
            policy.release(id);
            if (task != null) task.cancel(true);
            if (handle != null) handle.cancel();
        }
    }
}
