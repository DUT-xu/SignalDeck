# ADR-002 按数据语义配置 Caffeine 本地缓存

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [MKT-02、MKT-04](../../openspec/specs/market/spec.md) · [领域说明](../domain/market.md) · [NEWS-03](../../openspec/specs/news/spec.md) · [领域说明](../domain/news.md)

## 背景

行情变化快，历史序列较大，资讯游标和标的组合较多。一个过期时间不能表达全部可复用条件。

## 已实现的选择

快照写入缓存后仍按交易时段判断新鲜度。板块以分类为键。历史序列按代码列表、周期、复权及区间隔离。资讯的列表和详情分开设置寿命。旧快照降级保留来源时间。

## 取舍分析

本地读取避免额外网络往返。各进程独立，重启会丢失缓存，热点请求可能在多实例同时回源。共享缓存可减少重复调用，也会引入序列化、运维和一致性成本。

## 复审条件

按实例统计回源量、并发合并情况、陈旧命中和堆内存。新增实例后若配额或内存吃紧，再评估共享层和跨实例协调。

## 证据与验证

[MarketServiceImpl.java](../../src/main/java/com/hui/signaldeck/service/impl/MarketServiceImpl.java) · [MarketHistory.java](../../src/main/java/com/hui/signaldeck/service/impl/MarketHistory.java) · [MarketSectors.java](../../src/main/java/com/hui/signaldeck/service/impl/MarketSectors.java) · [MarketNews.java](../../src/main/java/com/hui/signaldeck/service/impl/MarketNews.java) · [MarketServiceTest.java](../../src/test/java/com/hui/signaldeck/service/impl/MarketServiceTest.java)

验证同一查询并发合并、午后开盘失效、复权隔离、上游失败后原时间保持。
