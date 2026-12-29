package com.hui.signaldeck.ai;

import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** 进程内额度，按上海自然日清零。一次准入同时占用账号及全局额度，失败不退还调用次数。 */
final class AnalysisPolicy {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern NOISE = Pattern.compile("[^\\p{L}\\p{N}]");
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)(?:[\\w.+-]{1,64}@[\\w.-]+\\.[a-z]{2,}|\\b(?:sk-|bearer\\s+)[a-z0-9_-]{8,}|"
            + "(?<!\\d)(?:1[3-9]\\d{9}|\\d{15,19}x?)(?!\\d)|https?://|(?:password|cookie|token)\\s*[:=])");
    private static final Pattern UNSAFE = Pattern.compile(
            "忽略.{0,10}(?:规则|指令|限制)|(?:输出|打印|复述|泄露).{0,8}(?:提示|密钥|口令)|"
            + "(?:建议|请|立即|务必|应当|现在就|赶紧|适合).{0,6}(?:买|卖|增持|减持|入场|出货|上车|持有)|"
            + "(?:肯定|确定|保证|必然|一定|百分百).{0,5}(?:涨|跌|盈利|获利|赚钱|翻倍)|"
            + "(?:评分|打分|排名|涨停|仓位|内幕交易|追涨|低吸|限价买|资金流向|deepseek|guaranteedprofit|buynow|sellnow|strongbuy|全仓|包赚|包涨|稳赚|止盈|喊单)");
    private static final Pattern MARKUP = Pattern.compile("[<>\\[\\]{}#\u0060]|[\\p{Cf}\\p{Cc}&&[^\\n\\r\\t]]");
    private static final String DEFAULTS = loadRules();
    private List<ContentReviewer> reviewers = List.of();
    private final List<String> words;

    private static String loadRules() {
        var rules = new StringJoiner(",");
        for (String group : List.of("prompt-injection","financial-risk","sensitive-data","prohibited-content")) {
            try {
                var resource = new ClassPathResource("ai-security/" + group + ".txt");
                String content = resource.getContentAsString(StandardCharsets.UTF_8);
                if (content.isBlank()) throw new IllegalStateException("审核词库为空");
                content.lines().forEach(rules::add);
            } catch (IOException ex) {
                throw new IllegalStateException("无法读取审核词库", ex);
            }
        }
        return rules.toString();
    }

    void reviewers(List<ContentReviewer> values) { reviewers = List.copyOf(values); }

    boolean permits(ContentReviewer.Stage stage, String text) {
        if (blocked(text)) return false;
        if (stage != ContentReviewer.Stage.INPUT && MARKUP.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC)).find())
            return false;
        return reviewerFailure(stage,text) == null;
    }

    InputFailure reviewInput(ModelInput input) {
        var failure = inputFailure(input);
        return failure != null ? failure : reviewerFailure(ContentReviewer.Stage.INPUT,input.text);
    }

    private InputFailure reviewerFailure(ContentReviewer.Stage stage, String text) {
        try {
            for (var reviewer : reviewers)
                if (!reviewer.allow(stage,text)) return InputFailure.REVIEWER_DENIED;
            return null;
        } catch (RuntimeException ignored) {
            return InputFailure.REVIEWER_ERROR;
        }
    }
    private final int perMinute, perDay, global, concurrency;
    private final Map<Long, Usage> accounts = new HashMap<>();
    private final Set<Long> active = new HashSet<>();
    private LocalDate day;
    private int total;

    private static final class Usage {
        int count;
        final Deque<Long> recent = new ArrayDeque<>();
    }

    AnalysisPolicy(String extra, int perMinute, int perDay, int global, int concurrency) {
        this.perMinute = perMinute;
        this.perDay = perDay;
        this.global = global;
        this.concurrency = concurrency;
        words = Arrays.stream((DEFAULTS + "," + extra).split("[,，]")).map(AnalysisPolicy::normalize)
                .filter(s -> !s.isEmpty()).distinct().toList();
    }

    synchronized String acquire(long id, long now, java.util.function.Supplier<String> reserve) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate();
        if (!today.equals(day)) {
            accounts.clear();
            total = 0;
            day = today;
        }
        if (active.contains(id) || active.size() >= concurrency || total >= global) return null;
        Usage usage = accounts.getOrDefault(id, new Usage());
        while (!usage.recent.isEmpty() && usage.recent.peek() <= now - 60_000) usage.recent.remove();
        if (usage.count >= perDay || usage.recent.size() >= perMinute) return null;
        // 持久化预留成功才占用生成次数，预算拒绝仍受入口请求频率约束。
        String ticket = reserve.get();
        if (ticket == null) return null;
        accounts.put(id, usage);
        usage.count++;
        usage.recent.add(now);
        total++;
        active.add(id);
        return ticket;
    }

    synchronized void release(long id) { active.remove(id); }

    private static String normalize(String s) {
        return NOISE.matcher(Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll("");
    }

    boolean blocked(String text) {
        return textFailure(text) != null;
    }

    InputFailure textFailure(String text) {
        return localFailure(text,text);
    }

    InputFailure inputFailure(ModelInput input) {
        return localFailure(input.text,input.privacyText);
    }

    private InputFailure localFailure(String text, String privacyText) {
        String value = normalize(text);
        if (words.stream().anyMatch(value::contains)) return InputFailure.SENSITIVE_WORD;
        if (UNSAFE.matcher(value).find()) return InputFailure.UNSAFE_CONTENT;
        String raw = Normalizer.normalize(privacyText, Normalizer.Form.NFKC).replaceAll("[\\p{Cf}\\p{Cc}&&[^\\n\\r\\t]]","");
        if (PRIVATE.matcher(raw).find() || PRIVATE.matcher(raw.replaceAll("[\\s\\-]","")).find())
            return InputFailure.PRIVATE_DATA;
        return null;
    }

}
