package com.hui.signaldeck.ai;

import dev.langchain4j.model.output.TokenUsage;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * 单实例本地账本。持有一个独占文件连接，预留和结算均在同一把锁下执行。
 * 只追加预留并原位结算，不存原始请求、行情、IP、提示词和模型输出。
 */
@Component
@Slf4j
final class AiLedger {
    enum Kind { TECHNICAL, SELECTION, FINANCE }
    // 给固定系统提示与协议开销留出空间，回归测试核对提示长度。
    static final int PROMPT_BYTES = 3072;
    boolean fits(String input) {
        return input.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= inputBudget - PROMPT_BYTES;
    }
    enum Outcome { DONE, FAILURE, CANCELLED, FALLBACK }
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private final String url;
    private final long accountTokens, globalTokens, dailyMicros;
    private final int inputBudget, outputBudget, accountCalls, globalCalls;
    private final BigDecimal inputPrice, outputPrice;
    private Connection db;
    private LocalDate warned;

    AiLedger(@Value("${security.ai.ledger-path:./.signaldeck/usage}") String path,
             @Value("${security.ai.account-tokens:50000}") long accountTokens,
             @Value("${security.ai.global-tokens:1000000}") long globalTokens,
             @Value("${security.ai.input-reserve:8192}") int inputBudget,
             @Value("${ai.deepseek.max-tokens:1400}") int outputBudget,
             @Value("${ai.deepseek.per-day:30}") int accountCalls,
             @Value("${ai.deepseek.global-per-day:500}") int globalCalls,
             @Value("${security.ai.daily-yuan:0}") BigDecimal dailyYuan,
             @Value("${security.ai.input-yuan-per-million:0}") BigDecimal inputPrice,
             @Value("${security.ai.output-yuan-per-million:0}") BigDecimal outputPrice) {
        if (path.isBlank() || path.contains(";") || accountTokens <= 0 || globalTokens <= 0 ||
                inputBudget <= PROMPT_BYTES || outputBudget <= 0 || accountCalls <= 0 || globalCalls <= 0 ||
                dailyYuan.signum() < 0 || inputPrice.signum() < 0 || outputPrice.signum() < 0 ||
                (dailyYuan.signum() > 0 && (inputPrice.signum() == 0 || outputPrice.signum() == 0)))
            throw new IllegalArgumentException("请检查 AI 预算和单价配置");
        this.url = "jdbc:h2:file:" + Path.of(path).toAbsolutePath().normalize() + ";WRITE_DELAY=0;TRACE_LEVEL_FILE=0";
        this.accountTokens = accountTokens;
        this.globalTokens = globalTokens;
        this.inputBudget = inputBudget;
        this.outputBudget = outputBudget;
        this.accountCalls = accountCalls;
        this.globalCalls = globalCalls;
        this.dailyMicros = dailyYuan.movePointRight(6).longValueExact();
        this.inputPrice = inputPrice;
        this.outputPrice = outputPrice;
        cost(inputBudget, outputBudget);
    }

    // 每百万 Token 的元价，乘以 Token 数即为微元。只在合计后向上取整。
    private long cost(int input, int output) {
        return inputPrice.multiply(BigDecimal.valueOf(input)).add(outputPrice.multiply(BigDecimal.valueOf(output)))
                .setScale(0, RoundingMode.CEILING).longValueExact();
    }

    private Connection database() throws SQLException {
        if (db != null && !db.isClosed()) return db;
        Connection opened = DriverManager.getConnection(url);
        try (var stmt = opened.createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ai_usage (
                    request_id VARCHAR(36) PRIMARY KEY, usage_day DATE NOT NULL, started_ms BIGINT NOT NULL,
                    account_id BIGINT NOT NULL, operation VARCHAR(16) NOT NULL, outcome VARCHAR(16) NOT NULL,
                    estimated BOOLEAN NOT NULL, input_tokens INT NOT NULL, output_tokens INT NOT NULL,
                    cost_micros BIGINT NOT NULL, finished_ms BIGINT
                )
                """);
            stmt.execute("CREATE INDEX IF NOT EXISTS usage_day_idx ON ai_usage(usage_day,account_id)");
        } catch (SQLException ex) {
            opened.close();
            throw ex;
        }
        db = opened;
        return db;
    }

    /** 先落盘再调用。崩溃后未结算记录保留全额，不因重启恢复当天额度。 */
    synchronized String reserve(long user, Kind kind, long now) {
        LocalDate day = Instant.ofEpochMilli(now).atZone(SHANGHAI).toLocalDate();
        long tokens = (long) inputBudget + outputBudget;
        long micros = cost(inputBudget, outputBudget);
        try {
            var connection = database();
            long all, mine, spent;
            int calls, userCalls;
            try (var query = connection.prepareStatement("""
                    SELECT COUNT(*), COUNT(CASE WHEN account_id=? THEN 1 END),
                      SUM(CAST(input_tokens AS BIGINT)+output_tokens),
                      SUM(CASE WHEN account_id=? THEN CAST(input_tokens AS BIGINT)+output_tokens ELSE 0 END),
                      SUM(cost_micros) FROM ai_usage WHERE usage_day=?
                    """)) {
                query.setLong(1, user);
                query.setLong(2, user);
                query.setObject(3, day);
                try (var rs = query.executeQuery()) {
                    rs.next();
                    calls = rs.getInt(1);
                    userCalls = rs.getInt(2);
                    all = rs.getLong(3);
                    mine = rs.getLong(4);
                    spent = rs.getLong(5);
                }
            }
            if (calls >= globalCalls || userCalls >= accountCalls || all > globalTokens - tokens ||
                    mine > accountTokens - tokens || (dailyMicros > 0 && spent > dailyMicros - micros)) {
                log.info("AI budget denied operation={}", kind);
                return null;
            }
            String id = UUID.randomUUID().toString();
            try (var insert = connection.prepareStatement("""
                    INSERT INTO ai_usage(request_id,usage_day,started_ms,account_id,operation,outcome,
                      estimated,input_tokens,output_tokens,cost_micros) VALUES(?,?,?,?,?,'RESERVED',TRUE,?,?,?)
                    """)) {
                insert.setString(1, id);
                insert.setObject(2, day);
                insert.setLong(3, now);
                insert.setLong(4, user);
                insert.setString(5, kind.name());
                insert.setInt(6, inputBudget);
                insert.setInt(7, outputBudget);
                insert.setLong(8, micros);
                insert.executeUpdate();
            }
            if (!day.equals(warned) && (all + tokens >= globalTokens * 0.8 ||
                    (dailyMicros > 0 && spent + micros >= dailyMicros * 0.8))) {
                warned = day;
                log.warn("AI budget reached 80% including reservations day={}", day);
            }
            return id;
        } catch (SQLException | RuntimeException e) {
            log.error("AI reservation failed type={}", e.getClass().getSimpleName());
            return null;
        }
    }

    synchronized void settle(String id, Outcome outcome, boolean dispatched, TokenUsage usage) {
        try (var update = database().prepareStatement("""
                UPDATE ai_usage SET outcome=?,estimated=?,input_tokens=?,output_tokens=?,cost_micros=?,finished_ms=?
                WHERE request_id=? AND outcome='RESERVED'
                """)) {
            boolean reported = usage != null && usage.inputTokenCount() != null && usage.inputTokenCount() > 0
                    && usage.outputTokenCount() != null && usage.outputTokenCount() > 0
                    && (usage.totalTokenCount() == null ||
                    usage.totalTokenCount() == (long) usage.inputTokenCount() + usage.outputTokenCount());
            int input = !dispatched ? 0 : reported ? usage.inputTokenCount() : inputBudget;
            int output = !dispatched ? 0 : reported ? usage.outputTokenCount() : outputBudget;
            update.setString(1, outcome.name());
            update.setBoolean(2, dispatched && !reported);
            update.setInt(3, input);
            update.setInt(4, output);
            update.setLong(5, cost(input, output));
            update.setLong(6, System.currentTimeMillis());
            update.setString(7, id);
            update.executeUpdate();
        } catch (SQLException | RuntimeException ex) {
            // 不重试生成，不丢已审核结果。原预留继续计入预算。
            log.error("AI settlement failed request={} type={}", id, ex.getClass().getSimpleName());
        }
    }

    @PreDestroy
    synchronized void close() throws SQLException {
        if (db != null) db.close();
    }
}
