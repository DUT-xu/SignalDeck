# ADR-001 MyBatis-Flex 与专用 Mapper 的职责

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [WATCH-01、WATCH-03](../../openspec/specs/watchlist/spec.md) · [领域说明](../domain/watchlist.md)

## 背景

账号与自选关系既有按实体查询，也有锁定用户、查询名额和恢复已取消关系等操作。

## 已实现的选择

项目引入 MyBatis-Flex。UserMapper、UserWatchlistMapper、SelectionMapper 继承 BaseMapper。自选列表用 QueryWrapper 限定用户和有效状态，名额查询使用参数化 SQL。财报与验证保留专用 Mapper，事务范围由调用服务控制。

## 取舍分析

通用方法降低重复映射成本，专用 SQL 便于审查锁和批处理。全部抽象为通用 CRUD 会隐藏 SQL 语义，全部手写则要重复处理常规映射。两者并用需要核对软删除、参数类型和索引。

## 复审条件

批量写入耗时增加、分库或变更逻辑删除约定时，先用真实执行计划和锁等待数据比较。H2 测试不能证明 MySQL 执行计划或隔离行为。

## 证据与验证

[pom.xml](../../pom.xml) · [UserWatchlistMapper.java](../../src/main/java/com/hui/signaldeck/mapper/UserWatchlistMapper.java) · [FinancialMapper.java](../../src/main/java/com/hui/signaldeck/mapper/FinancialMapper.java) · [ValidationMapper.java](../../src/main/java/com/hui/signaldeck/mapper/ValidationMapper.java) · [WatchlistServiceTest.java](../../src/test/java/com/hui/signaldeck/service/impl/WatchlistServiceTest.java)

核对 listActive 的用户条件与排序。回归跨账号隔离、取消后恢复和并发最后名额。
