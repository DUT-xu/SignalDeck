package com.hui.signaldeck.service.impl;

import cn.hutool.core.util.IdUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.exception.ErrorCode;
import com.hui.signaldeck.integration.fuyao.FuyaoFailure;
import com.hui.signaldeck.service.MarketService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static com.hui.signaldeck.service.impl.MarketReference.*;

/** 所有读写均按会话用户隔离。写入先锁用户行，空列表的首次并发添加也能串行分配名额。 */
@Service
public class WatchlistService {
    private static final int LIMIT = 100;
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final MarketService market;

    public WatchlistService(JdbcTemplate db, TransactionTemplate transaction, MarketService market) {
        this.db = db;
        this.transaction = transaction;
        this.market = market;
    }

    public record Item(String thscode, String assetType, int sortOrder, boolean pinned,
                       BigDecimal followPrice, LocalDateTime followTime, String remark) {}
    public record View(String owner, boolean initialized, String version, List<Item> items) {}
    public record Change(String version, String thscode, List<String> codes, Boolean pinned, String remark) {}

    public View list(long user) {
        var items = db.query("""
                SELECT thscode, assetType, sortOrder, isPinned, followPrice, followTime, remark
                FROM user_watchlist WHERE userId=? AND isDelete=0
                ORDER BY isPinned DESC, sortOrder, id
                """, (rs, i) -> new Item(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4),
                rs.getBigDecimal(5), rs.getTimestamp(6).toLocalDateTime(), rs.getString(7)), user);
        // 已清空过的账号仍有历史，其他设备的旧 localStorage 不应重新填满列表。
        boolean initialized = !items.isEmpty() || !db.queryForList(
                "SELECT 1 FROM user_watchlist WHERE userId=? LIMIT 1", Integer.class, user).isEmpty();
        String version = DigestUtil.sha256Hex(user + ":" + initialized + ":" + items);
        return new View(Long.toString(user), initialized, version, items);
    }

    private static BusinessException invalidChange() {
        return new BusinessException(ErrorCode.PARAMS_ERROR, "自选股参数不正确");
    }

    private static List<String> codes(List<String> input) {
        if (input == null || input.isEmpty() || input.size() > LIMIT) throw invalidChange();
        return input.stream().map(MarketReference::code).toList();
    }

    private void verify(List<String> codes) {
        if (!market.supportsWatchlist(codes))
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "包含暂不支持的标的");
    }

    // 网络访问放在事务外。历史列表导入时无法还原当时的价格，不使用今天的报价代替。
    public View change(long user, String action, Change change) {
        if (change == null || change.version() == null) throw invalidChange();
        boolean importing = "import".equals(action);
        boolean sorting = "sort".equals(action);
        String symbol = importing || sorting ? null : code(change.thscode());
        List<String> batch = importing || sorting ? codes(change.codes()) : List.of();
        BigDecimal price = null;
        if (importing || "add".equals(action)) {
            View current = list(user);
            if (importing && current.initialized()) return current;
            if (!importing && current.items().stream().anyMatch(i -> i.thscode().equals(symbol))) return current;
            checkVersion(change, current);
            if (current.items().size() >= LIMIT) throw new BusinessException(40901, "自选股已满");
            verify(importing ? batch : List.of(symbol));
            if (!importing) price = latestPrice(symbol);
        }
        final BigDecimal followPrice = price;
        return transaction.execute(status -> {
            if (db.queryForList("SELECT id FROM `user` WHERE id=? AND isDelete=0 FOR UPDATE",
                    Long.class, user).isEmpty()) throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
            View current = list(user);
            if (importing && current.initialized()) return current;
            var items = current.items();
            boolean present = items.stream().anyMatch(i -> i.thscode().equals(symbol));
            if (("add".equals(action) && present) || ("remove".equals(action) && !present)) return current;
            checkVersion(change, current);
            switch (action) {
                case "import" -> {
                    int slot = 0;
                    for (String value : new LinkedHashSet<>(batch)) {
                        slot++;
                        insert(user, value, slot, slot, null);
                    }
                }
                case "add" -> add(user, symbol, items, followPrice);
                case "remove" -> db.update("""
                        UPDATE user_watchlist SET isDelete=1, slotNo=NULL, isPinned=0
                        WHERE userId=? AND thscode=? AND isDelete=0
                        """, user, symbol);
                case "edit" -> {
                    if (!present || change.pinned() == null || change.remark() == null
                            || change.remark().length() > 500) throw invalidChange();
                    db.update("""
                            UPDATE user_watchlist SET isPinned=?, remark=?
                            WHERE userId=? AND thscode=? AND isDelete=0
                            """, change.pinned(), change.remark().strip(), user, symbol);
                }
                case "sort" -> sort(user, items, batch);
                default -> throw invalidChange();
            }
            return list(user);
        });
    }

    private static void checkVersion(Change change, View current) {
        if (!current.version().equals(change.version()))
            throw new BusinessException(40900, "自选股已更新，请刷新后重试");
    }

    private BigDecimal latestPrice(String symbol) {
        try {
            return market.quotes(symbol).items().stream()
                    .filter(q -> symbol.equals(q.thscode()) && !q.stale())
                    .map(q -> q.lastPrice()).filter(p -> p != null && p.signum() > 0).findFirst().orElse(null);
        } catch (FuyaoFailure ignored) {
            return null;
        }
    }

    private void add(long user, String symbol, List<Item> items, BigDecimal price) {
        if (items.size() >= LIMIT) throw new BusinessException(40901, "自选股已满");
        var slots = new BitSet(LIMIT + 1);
        db.queryForList("SELECT slotNo FROM user_watchlist WHERE userId=? AND isDelete=0",
                Integer.class, user).forEach(slots::set);
        int slot = slots.nextClearBit(1);
        int order = items.stream().mapToInt(Item::sortOrder).max().orElse(0) + 1;
        // 误点取消后可恢复原备注。加入时间和价格按本次关注重新记录。
        int restored = db.update("""
                UPDATE user_watchlist SET isDelete=0, slotNo=?, sortOrder=?, followPrice=?,
                       followTime=CURRENT_TIMESTAMP(3), isPinned=0
                WHERE userId=? AND thscode=? AND isDelete=1
                """, slot, order, price, user, symbol);
        if (restored == 0) insert(user, symbol, slot, order, price);
    }

    private void insert(long user, String symbol, int slot, int order, BigDecimal price) {
        db.update("""
                INSERT INTO user_watchlist (id,userId,thscode,assetType,slotNo,sortOrder,followPrice)
                VALUES (?,?,?,?,?,?,?)
                """, IdUtil.getSnowflakeNextId(), user, symbol, index(symbol) ? "a-share-index" : "a-share",
                slot, order, price);
    }

    private void sort(long user, List<Item> items, List<String> order) {
        var remaining = new HashMap<String, Boolean>();
        items.forEach(i -> remaining.put(i.thscode(), i.pinned()));
        if (items.size() != order.size()) throw invalidChange();
        var updates = new ArrayList<Object[]>();
        for (int i = 0; i < order.size(); i++) {
            String symbol = order.get(i);
            if (!Objects.equals(remaining.remove(symbol), items.get(i).pinned())) throw invalidChange();
            updates.add(new Object[]{i + 1, user, symbol});
        }
        db.batchUpdate("UPDATE user_watchlist SET sortOrder=? WHERE userId=? AND thscode=? AND isDelete=0", updates);
    }
}
