# 缓存设计与故障处理

填写 [缓存设计单](templates/cache.md)。区分可复用时间、最大保留时间、响应数据时间和页面轮询间隔。跨日历边界参照 MKT-02。下表对应 [ADR-002](../adr/002-local-cache.md)。

| 现有对象 | 键与容量 | 复用或失效 |
|---|---|---|
| [行情快照](../../src/main/java/com/hui/signaldeck/service/impl/MarketServiceImpl.java) | 标的，最多 10000 条 | 写后 5 分钟过期，盘中另判短 TTL 和开盘边界 |
| [历史行情](../../src/main/java/com/hui/signaldeck/service/impl/MarketHistory.java) | 代码列表、周期、复权、起止日，每个缓存最大权重 100000 | live 5 分钟，past 6 小时。单键权重为 10 加所有序列的 K 线根数 |
| [板块](../../src/main/java/com/hui/signaldeck/service/impl/MarketSectors.java) | industry 与 cn_concept，最多两项 | 写后 5 分钟过期，页面排序、分页不产生新分类 |
| [资讯](../../src/main/java/com/hui/signaldeck/service/impl/MarketNews.java) | 频道和查询维度，按内容拆缓存 | 各项寿命见 [NEWS-03](../domain/news.md) |
| [选股解释](../../doc/sql/selection.sql) | run_id、code、prompt_version | 按证据和版本持久化，不套用行情 TTL |

## 可执行的评审问题

1. 谁可以共享这份数据？公告等公共事实可按标的复用。会话、备注或个性化内容不得进入公共键。跨用户测试用相同代码、不同账号。
2. 键是否包含每个改变结果的维度？例如同一代码的前复权和不复权必须隔离。省略日期时先按上海时区展开。
3. 值长短是否悬殊？例如两只各有 61 根的历史结果权重为 132，空结果也有 10。权重不代表堆内存字节，容量判断要结合真实对象大小和 JVM 指标。
4. 失效后能否使用旧值？明确最大年龄、原时间、陈旧标记和不可用状态。权限错误与临时失败要分别定义。不能把异常缓存为空榜或零价格。
5. 并发与重启怎样表现？同键并发统计实际回源次数。模拟进程重启、两个实例同时请求和供应商冷却，按路径观察加载耗时、合并率、失败与陈旧命中。建议观测项不代表已有监控。
6. 代码改动后复测上海跨日、12:59:59 到 13:00、同键并发、不同复权和旧值超龄。参照 [MarketServiceTest](../../src/test/java/com/hui/signaldeck/service/impl/MarketServiceTest.java)。
