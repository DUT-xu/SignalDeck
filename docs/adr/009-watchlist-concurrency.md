# ADR-009 自选写入结合版本校验和用户行锁

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [WATCH-01、WATCH-02、WATCH-03、WATCH-04](../../openspec/specs/watchlist/spec.md) · [领域说明](../domain/watchlist.md)

## 背景

同一账号可从多设备编辑备注、拖动、导入和争用最后一个名额。单股票唯一约束无法限制集合容量。

## 已实现的选择

集合版本由用户、初始化状态与条目生成。写入先做必要的事务外核验，再锁定有效用户行，重读并按操作处理幂等与版本冲突。名额和股票分别有唯一约束。前端冲突后重新同步。

## 取舍分析

仅用最后写入覆盖会丢失跨设备修改。按用户串行写操作降低冲突面，热门账号仍可能等待。外部报价不得延长持锁时间。

## 复审条件

引入分组、批量操作或多库写入时复查版本作用域、锁顺序、名额共享和取消恢复语义。

## 证据与验证

[WatchlistService.java](../../src/main/java/com/hui/signaldeck/service/impl/WatchlistService.java) · [UserMapper.java](../../src/main/java/com/hui/signaldeck/mapper/UserMapper.java) · [user_watchlist.sql](../../doc/sql/user_watchlist.sql) · [WatchlistServiceTest.java](../../src/test/java/com/hui/signaldeck/service/impl/WatchlistServiceTest.java) · [watchlist.test.js](../../signaldeck-front/tests/watchlist.test.js)

复测 concurrentLastSlot、重复导入、分组排序及冲突后保留其他设备备注。
