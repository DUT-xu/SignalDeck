# 架构决策记录

当一项选择会影响多个模块、产生持久数据或增加迁移成本时，记录约束、取舍和重审时机。前 10 份根据源码、已有资料及测试回溯整理。已实现部分可查证，替代方案与取舍为本次分析，未声称当时团队比较过这些选项。ADR-008 只记录试运行方案。

| 记录 | 解决的问题 | 关联规则 |
|---|---|---|
| [ADR-001](./001-persistence.md) | MyBatis-Flex 与专用 Mapper 的职责 | WATCH-01、WATCH-03 |
| [ADR-002](./002-local-cache.md) | 按数据语义配置 Caffeine 本地缓存 | MKT-02、MKT-04、NEWS-03 |
| [ADR-003](./003-ai-services.md) | 通过 LangChain4j AI Services 固定分析输入 | AI-01、AI-04 |
| [ADR-004](./004-post-sse.md) | POST SSE 与逐字展示分离 | AI-02、AI-03 |
| [ADR-005](./005-typescript.md) | Vue 严格类型与接口契约检查 | MKT-03、AUTH-01 |
| [ADR-006](./006-scoring.md) | 评分与模型解读分离 | SEL-03、SEL-04、AI-02 |
| [ADR-007](./007-publication.md) | 持久化发布批次与公共解读 | SEL-01、SEL-02、AI-02 |
| [ADR-008](./008-finance-pilot.md) | 技术与财报按 75% 和 25% 试运行 | FIN-01、FIN-02、FIN-03、SEL-04 |
| [ADR-009](./009-watchlist-concurrency.md) | 自选写入结合版本校验和用户行锁 | WATCH-01、WATCH-02、WATCH-03、WATCH-04 |
| [ADR-010](./010-validation.md) | 冻结信号后按窗口结算与配对 | VAL-01、VAL-02、VAL-03 |
| [ADR-011](./011-ai-budget.md) | 单实例模型调用预留、结算与审计 | AI-04、AI-05、AI-06、AUTH-03 |
| [ADR-012](./012-ai-review.md) | 限制模型输入与可选审核器权限 | AI-07、AI-09、AI-13 |
| [ADR-013](./013-ai-fact-check.md) | 按当前证据核对可识别的金融断言 | AI-08 |
| [ADR-014](./014-ai-reviewed-stream.md) | 以章节为技术分析交付边界 | AI-09、AI-10 |
| [ADR-015](./015-upstream-circuit.md) | 按上游业务资源独立熔断 | AI-11、MKT-05、NEWS-04 |
| [ADR-016](./016-entry-flow.md) | 按业务组限制单实例入口 QPS | AUTH-04、AI-12、MKT-06、NEWS-05 |

## 维护方式

1. 先按领域编号查 [主规格](../../openspec/specs/) 与相邻记录。局部重命名、样式调整通常不需要新 ADR。
2. 使用 [决策模板](../engineering/templates/decision.md)。分配未使用的三位编号，记录实际日期和提案。提议中保留尚未验证的假设，采纳时补证据。
3. 新选择改变旧决定时新增记录并双向标记替代关系。保留旧记录的适用版本和历史证据。同步索引、验收规格及测试入口。
4. 运行 [资产检查](../engineering/README.md)。若发现规则与代码冲突，记录在变更中核实，不从 ADR 反推新业务要求。
