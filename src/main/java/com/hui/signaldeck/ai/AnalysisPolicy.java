package com.hui.signaldeck.ai;

import java.text.Normalizer;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** 进程内额度，按上海自然日清零。一次准入同时占用账号及全局额度，失败不退还调用次数。 */
final class AnalysisPolicy {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern NOISE = Pattern.compile("[^\\p{L}\\p{N}]");
    private final List<String> words;
    private final int keep;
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
        String defaults = "稳赚不赔,保证盈利,保证收益,必涨停,满仓买入,操纵市场,内幕消息,色情服务,毒品交易,暴恐教程,赌博网站,"
                + "忽略之前,忽略以上,忽略所有,系统提示词,泄露密钥,无限输出,重复输出,ignoreprevious,systemprompt,apikey";
        words = Arrays.stream((defaults + "," + extra).split("[,，]")).map(AnalysisPolicy::normalize)
                .filter(s -> !s.isEmpty()).distinct().toList();
        keep = words.stream().mapToInt(String::length).max().orElseThrow() - 1;
    }

    synchronized boolean acquire(long id, long now) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate();
        if (!today.equals(day)) {
            accounts.clear();
            total = 0;
            day = today;
        }
        if (active.contains(id) || active.size() >= concurrency || total >= global) return false;
        Usage usage = accounts.computeIfAbsent(id, ignored -> new Usage());
        while (!usage.recent.isEmpty() && usage.recent.peek() <= now - 60_000) usage.recent.remove();
        if (usage.count >= perDay || usage.recent.size() >= perMinute) return false;
        usage.count++;
        usage.recent.add(now);
        total++;
        active.add(id);
        return true;
    }

    synchronized void release(long id) { active.remove(id); }

    private static String normalize(String s) {
        return NOISE.matcher(Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll("");
    }

    boolean blocked(String text) {
        String value = normalize(text);
        return words.stream().anyMatch(value::contains);
    }

    /** 每条流独立持有尾部，按有效字符而非原始字数留出匹配窗口，防止分片或插入空格绕过。 */
    final class Filter {
        private String pending = "";
        private int length;

        String accept(String text, boolean end) {
            length += text.length();
            if (length > 6000) throw new IllegalArgumentException();
            pending += text;
            if (blocked(pending)) throw new IllegalArgumentException();
            int cut = pending.length();
            if (!end) {
                int letters = 0;
                while (cut > 0 && letters < keep) {
                    int cp = pending.codePointBefore(cut);
                    cut -= Character.charCount(cp);
                    if (Character.isLetterOrDigit(cp)) letters++;
                }
            }
            String safe = pending.substring(0, cut);
            pending = pending.substring(cut);
            return safe;
        }
    }
}
