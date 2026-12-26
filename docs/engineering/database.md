# 持久化与数据库变更

结合 [ADR-001](../adr/001-persistence.md)、[ADR-009](../adr/009-watchlist-concurrency.md) 与 [迁移评审单](templates/migration.md) 使用。下列示例只读，不触发业务库操作。

## 从不变量选实现

- 单表条件查询参考 [UserWatchlistMapper](../../src/main/java/com/hui/signaldeck/mapper/UserWatchlistMapper.java)，用 QueryWrapper 明确用户和有效行条件。JOIN、行锁、批量和聚合优先保留可审阅的 SQL 与参数绑定。排序字段需要白名单。
- 集合约束参考 [WatchlistService](../../src/main/java/com/hui/signaldeck/service/impl/WatchlistService.java)。目录与报价先取，事务内锁定用户、重读、判断幂等、验证版本、更新，再返回新列表。锁顺序应统一，事务内不等待大模型或行情服务。
- 已发布数据先查 [表依赖](../architecture.md) 和 [ADR-007](../adr/007-publication.md)。批次 JSON 新增字段要验证旧行反序列化。换算法时保留版本，不覆盖已冻结信号。

## 只读核验示例

以 WATCH-01 为例，在授权隔离库检查有效行数量、名额与唯一代码。结果应为空。该查询不能证明应用在并发下正确，仍需事务回归。

```sql
SELECT userId, COUNT(*) AS active_rows
FROM user_watchlist
WHERE isDelete = 0
GROUP BY userId
HAVING COUNT(*) > 100
    OR COUNT(DISTINCT slotNo) <> COUNT(*)
    OR COUNT(DISTINCT thscode) <> COUNT(*)
    OR MIN(slotNo) < 1 OR MAX(slotNo) > 100;
```

## 新增字段的通用顺序

1. 先核对现有 [约束](../../doc/sql/user_watchlist.sql)、数据量、索引前缀、写入者与回读者。为新库和存量库分别准备说明，避免重复运行建表脚本。
2. 先增加兼容字段，允许旧写入路径继续工作。批量回填定义游标、进度记录、重复执行和异常样本处理。
3. 新旧读路径对比数量、空值与耗时，再切换读取。若结果不符先恢复旧读取，保留新数据供排查。
4. 收紧约束或删列另行评审。核对 MySQL DDL 锁影响与可恢复备份，不能把应用事务回滚当作结构回滚。
5. 用 H2 验证业务约束，再按需要在隔离 MySQL 核验索引、锁等待及执行计划。记录两者覆盖差异。
