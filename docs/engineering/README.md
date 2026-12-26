# 工程资产使用指南

从实际任务进入。先读对应主规格和领域说明，再挑选下表中适用的资料，将模板内容填入现有 OpenSpec 变更。无需复制整套文档。

| 开发任务 | 操作手册 | 可复制资产 | 关联决策 |
|---|---|---|---|
| 新增行情读取或第三方接入 | [后端与扶摇](backend.md) | [接口契约单](templates/endpoint.md) | ADR-001、002 |
| 为热数据增加缓存 | [缓存设计](cache.md) | [缓存设计单](templates/cache.md) | ADR-002、007 |
| 新表、索引、并发写入 | [持久化与迁移](database.md) | [迁移评审单](templates/migration.md) | ADR-001、009 |
| 调整选股或财报公式 | [金融计算](financial.md) | [指标口径单](templates/metric.md) | ADR-006 至 008、010 |
| 新增模型解读或流式事件 | [AI 与事件流](ai.md) | [模型任务模板](templates/agent.md) | ADR-003、004 |
| 新页面、卡片或图表 | [前端设计与交互](frontend.md) | [组件骨架](templates/component.md) | ADR-005 |
| 跨模块选型 | [决策索引](../adr/README.md) | [ADR 模板](templates/decision.md) | 按受影响规则选择 |

## 一次复用示例

要给财报面板新增一个同行比较指标，可从 FIN-02 开始。

1. 用指标单写明分子、分母、报告期与不可比样本。只展示时不改变 FIN-03，参与计分时补齐权重总和与入选边界。
2. 用接口单记录供应商字段、空值和前端类型。查缓存单决定是否需要新快照版本。若需要补列，另填迁移评审单。
3. 设计里引用 ADR-008。若改变现有权重，写新 ADR 并核对 SEL-04 的详情保存下界，以及 VAL-01 历史批次隔离。
4. 复用组件骨架显示加载、无样本和失败状态。若模型需解释新指标，先补证据清单与核验用例。
5. 在 tasks.md 关联样本与实际测试。当前示例仅说明研发步骤，没有新增财报字段。

## 本地自测

使用仓库前端同一 Node 24 环境，从根目录执行以下命令。无需新增 npm 依赖。

```powershell
node tools/engineering/check.mjs
node --test tools/engineering/examples.test.mjs
node tools/openspec/check.mjs
```

第一项检查文档相对路径、ADR 编号与索引、规则引用和证据。第二项读取 [合成输入与预期](fixtures/examples.json)，调用现有 TypeScript 函数，完全离线。第三项使用已安装的仓库版 OpenSpec。它们无需真实凭据，也不写业务库。回归范围另见 [验证清单](../standards/verification.md)。
