package com.hui.signaldeck.ai;

import com.hui.signaldeck.security.RequestGate;
import com.hui.signaldeck.integration.UpstreamGuard;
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
import java.util.function.Consumer;
import java.util.concurrent.*;

@lombok.extern.slf4j.Slf4j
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
    private final AiLedger ledger;
    private final ExecutorService workers;
    private final int timeout;
    private UpstreamGuard protection = UpstreamGuard.disabled();

    @org.springframework.beans.factory.annotation.Autowired
    void protection(UpstreamGuard protection) { this.protection = protection; }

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
            @Value("${ai.deepseek.sensitive-words:}") String words, AiLedger ledger) {
        this.ledger = ledger;
        this.facts = facts;
        this.timeout = timeout;
        this.agent = enabled && !key.isBlank() ? TechnicalAgent.create(url, key, model, tokens, timeout) : null;
        this.policy = new AnalysisPolicy(words, perMinute, perDay, global, concurrency);
        workers = new ThreadPoolExecutor(0, concurrency, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void reviewers(java.util.List<ContentReviewer> values) { policy.reviewers(values); }

    @PreDestroy
    void close() { workers.shutdownNow(); }

    @AuthCheck
    @PostMapping(value = "/technical", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequestGate.Guard(RequestGate.Route.AI)
    public SseEmitter analyze(@SessionAttribute(value = UserConstant.USER_LOGIN_STATE, required = false) User user,
                              jakarta.servlet.http.HttpServletRequest http) {
        var stream = new SseEmitter(timeout * 1000L);
        if (user == null || user.getId() == null) return reject(stream, "请重新登录。");
        var request = AiRequests.read(http, Question.class);
        if (request == null || !AiRequests.validCode(request.code())) {
            InputFailure.INVALID_REQUEST.record(AiLedger.Kind.TECHNICAL,InputFailure.Stage.REQUEST);
            return reject(stream, "请选择有效的 A 股股票。");
        }
        String question = TechnicalAgent.promptFor(request.focus());
        if (request.question() != null || question == null) {
            InputFailure.UNSUPPORTED_PROMPT.record(AiLedger.Kind.TECHNICAL,InputFailure.Stage.PRESET);
            return reject(stream, "unsupported", "请从预设的技术分析方向中选择。");
        }
        var failure = policy.textFailure(question);
        if (failure != null) {
            failure.record(AiLedger.Kind.TECHNICAL,InputFailure.Stage.PRESET);
            return reject(stream, "该分析方向暂不可用，请选择其他方向。");
        }
        if (agent == null) return reject(stream, "技术分析服务暂未启用，请联系管理员。");
        return launch(user.getId(),stream,AiLedger.Kind.TECHNICAL,s -> s.start(request.code(),question), () -> {});
    }

    private SseEmitter launch(long id, SseEmitter stream, AiLedger.Kind kind, Consumer<Session> work, Runnable cleanup) {
        long now = System.currentTimeMillis();
        // 缓存命中和账号限额拒绝都不进入熔断资源。熔断拒绝不预留账本。
        var call = protection.call(UpstreamGuard.Resource.MODEL);
        var ticket = policy.acquire(id, now, () -> call.tryEnter() ? ledger.reserve(id, kind, now) : null);
        if (ticket == null) {
            call.close();
            cleanup.run();
            if (call.blocked()) return reject(stream,"fallback","AI 服务暂时不可用，请稍后重试。");
            return reject(stream, "请求较多、额度不足或服务暂不可用，请稍后再试。");
        }
        var session = new Session(id, stream, cleanup, ticket, call, kind);
        stream.onCompletion(session::cancel);
        stream.onTimeout(session::timedOut);
        stream.onError(error -> session.cancel());
        try {
            session.task = workers.submit(() -> work.accept(session));
        } catch (RejectedExecutionException e) {
            session.finish("failure", "服务繁忙，请稍后再试。");
        }
        return stream;
    }

    private final java.util.Set<String> explaining = ConcurrentHashMap.newKeySet();

    private static final String UNAVAILABLE = "AI 解读暂时不可用，请稍后重试。";

    SseEmitter explain(long user, String key, SelectionNarrative facts, String cached, Consumer<String> save) {
        var stream = new SseEmitter(timeout * 1000L);
        if (cached != null && facts.rejection(cached,policy) == null) {
            try {
                stream.send(SseEmitter.event().name("delta").data(JSON.writeValueAsBytes(cached), UTF8_TEXT));
            } catch (IOException ex) { stream.completeWithError(ex); return stream; }
            return reject(stream,"done","完成");
        }
        var kind = facts.facts().containsKey("财报期") ? AiLedger.Kind.FINANCE : AiLedger.Kind.SELECTION;
        if (agent == null) {
            log.warn("选股解读未调用 operation={} reason=disabled",kind);
            return reject(stream,"fallback",UNAVAILABLE);
        }
        ModelInput input;
        try {
            input = ModelInput.selection(facts);
        } catch (ModelInput.InvalidFacts invalid) {
            InputFailure.INVALID_FACTS.record(kind,InputFailure.Stage.FACTS);
            return reject(stream,"fallback",UNAVAILABLE);
        }
        var failure = policy.inputFailure(input);
        if (failure != null) {
            failure.record(kind,InputFailure.Stage.FACTS);
            return reject(stream,"fallback",UNAVAILABLE);
        }
        if (!explaining.add(key)) return reject(stream,"failure","解读正在生成，请稍后查看。");
        return launch(user,stream,kind,s -> s.explain(input,facts,save), () -> explaining.remove(key));
    }

    static SseEmitter reject(SseEmitter stream, String message) {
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
        VerifiedReport verified;
        volatile Future<?> task;
        StreamingHandle handle;
        volatile boolean closed;
        final String ticket;
        final UpstreamGuard.Call call;
        final AiLedger.Kind kind;
        boolean dispatched;
        dev.langchain4j.model.output.TokenUsage usage;

        final Runnable cleanup;
        Session(long id, SseEmitter stream, Runnable cleanup, String ticket, UpstreamGuard.Call call, AiLedger.Kind kind) {
            this.kind = kind;
            this.call = call;
            this.ticket = ticket;
            this.id = id;
            this.stream = stream;
            this.cleanup = cleanup;
        }

        synchronized boolean dispatch(ModelInput input) {
            if (closed) return false;
            var failure = ledger.fits(input.text) ? policy.reviewInput(input) : InputFailure.INPUT_TOO_LARGE;
            if (failure != null) {
                failure.record(kind,InputFailure.Stage.DISPATCH);
                finish("failure", "本次数据未通过输入检查。");
                return false;
            }
            dispatched = true;
            return true;
        }

        // 公共解读必须整段校验后才能展示和缓存，防止先输出错误评分再撤回。
        void explain(ModelInput input, SelectionNarrative narrative, Consumer<String> save) {
            send("status","正在核对入选依据和风险…");
            if (!dispatch(input)) return;
            try {
                var responseStream = narrative.facts().containsKey("财报期")
                        ? agent.explainCombined(input.text) : agent.explain(input.text);
                responseStream
                    .onPartialResponseWithContext((part,ctx) -> {
                        synchronized (this) {
                            if (closed) ctx.streamingHandle().cancel();
                            else handle = ctx.streamingHandle();
                        }
                    })
                    .onCompleteResponse(response -> {
                        synchronized (this) {
                            if (closed) return;
                            usage = response.tokenUsage();
                            String value = SelectionNarrative.clean(response.aiMessage() == null ? null : response.aiMessage().text());
                            String reason = response.finishReason() == FinishReason.STOP
                                    ? narrative.rejection(value,policy) : "finish_" + response.finishReason();
                            if (reason != null) {
                                log.warn("选股解读未展示 operation={} reason={}",kind,reason);
                                finish("fallback", "too_long".equals(reason)
                                        ? "本次解读过长，未展示。请重新获取。"
                                        : "本次解读未通过内容或数据核验，请重新获取。");
                                return;
                            }
                            try { save.accept(value); }
                            catch (RuntimeException ex) {
                                // 缓存失败不丢弃已通过检查的解读，不重复消耗模型额度。
                                log.warn("选股解读缓存写入失败 operation={}",kind);
                            }
                            for (String sentence : value.split("(?<=。)")) send("delta", JSON.writeValueAsString(sentence));
                            finish("done","完成");
                        }
                    })
                    .onError(this::modelFailure).start();
            } catch (RuntimeException ex) { modelFailure(ex); }
        }

        synchronized void modelFailure(Throwable error) {
            if (closed) return;
            if (!(error instanceof CancellationException)) call.failed();
            log.warn("AI 请求失败 type={}",error.getClass().getSimpleName());
            if (kind == AiLedger.Kind.TECHNICAL) finish("failure", "模型暂时不可用，请稍后重试。");
            else finish("fallback",UNAVAILABLE);
        }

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
                var model = report.modelFacts(code);
                var input = ModelInput.technical(question,model);
                var periods = FactCheck.periods(model,report);
                verified = new VerifiedReport(policy,periods,section -> send("delta",JSON.writeValueAsString(section)));
                send("status","正在生成并逐段核验分析…");
                if (!dispatch(input)) return;
                agent.analyze(input.text)
                        .onPartialResponseWithContext((part, ctx) -> partial(part.text(), ctx.streamingHandle()))
                        .onCompleteResponse(response -> {
                            synchronized (this) {
                                if (closed) return;
                                usage = response.tokenUsage();
                                if (response.finishReason() == FinishReason.STOP) review("",true);
                                else finish("failure", "本次分析未完整生成，请稍后重试。");
                            }
                        })
                        .onError(this::modelFailure)
                        .start();
            } catch (ModelInput.InvalidFacts invalid) {
                InputFailure.INVALID_FACTS.record(kind,InputFailure.Stage.FACTS);
                finish("failure","本次数据未通过输入检查。");
            } catch (RuntimeException e) {
                if (dispatched) modelFailure(e);
                else finish("failure", "暂时无法生成分析，请确认标的及行情数据后重试。");
            }
        }

        synchronized void partial(String text, StreamingHandle upstream) {
            if (closed) { upstream.cancel(); return; }
            handle = upstream;
            review(text,false);
        }

        private void review(String text, boolean end) {
            try {
                switch (verified.accept(text,end)) {
                    case ACCEPTED -> { if (end) finish("done","完成"); }
                    case BLOCKED -> finish("failure","后续内容未通过安全审核，已停止生成。");
                    case UNVERIFIED -> finish("fallback",verified.fallback());
                    case INCOMPLETE -> finish("failure","报告结构不完整，请稍后重试。");
                    case UNSUPPORTED -> finish("unsupported","请选择预设的分析方向。");
                }
            } catch (RuntimeException ignored) {
                finish("failure","无法完成内容核验，已停止生成。");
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
            send(event, message);
            if (closed) return;
            release(switch (event) {
                case "done" -> AiLedger.Outcome.DONE;
                case "fallback" -> AiLedger.Outcome.FALLBACK;
                default -> AiLedger.Outcome.FAILURE;
            });
            stream.complete();
            if (!"done".equals(event) && handle != null) handle.cancel();
        }

        private void release(AiLedger.Outcome outcome) {
            closed = true;
            try (call) { ledger.settle(ticket, outcome, dispatched, usage); }
            finally {
                policy.release(id);
                cleanup.run();
            }
        }

        synchronized void timedOut() {
            if (!closed && dispatched) call.failed();
            cancel();
        }

        synchronized void cancel() {
            if (closed) return;
            release(AiLedger.Outcome.CANCELLED);
            if (task != null) task.cancel(true);
            if (handle != null) handle.cancel();
        }
    }
}
