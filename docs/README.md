# SignalDeck 研发知识索引

本目录记录仓库当前实现和研发约定。适用基线为 V1-research、V2-finance-pilot 和现有 Vue 3 前端。开始新需求先根据下表选领域，再查规则末尾的源码和回归入口。原始方案、试算和 SQL 保留在 doc/。

## 从需求找到规则

| 需求 | 规则 | 主规格 | 关键边界 |
|---|---|---|---|
| [用户与会话](domain/account.md) | AUTH-01 至 05 | [验收场景](../openspec/specs/account/spec.md) | 登录、角色、预览隔离、注册与登录限流、刷新恢复导航 |
| [行情与 K 线](domain/market.md) | MKT-01 至 07 | [验收场景](../openspec/specs/market/spec.md) | 标的、时钟、复权、板块、指数成分股 |
| [自选股](domain/watchlist.md) | WATCH-01 至 05 | [验收场景](../openspec/specs/watchlist/spec.md) | 名额、首次导入、版本、排序、自选资讯同步 |
| [资讯](domain/news.md) | NEWS-01 至 06 | [验收场景](../openspec/specs/news/spec.md) | 频道、游标、缓存、自选资讯 |
| [AI 洞察](domain/ai.md) | AI-01 至 13 | [验收场景](../openspec/specs/ai/spec.md) | 事实核验、内容审核、脱敏日志、SSE、凭据、限流、预算和熔断 |
| [行业选股](domain/selection.md) | SEL-01 至 04 | [验收场景](../openspec/specs/selection/spec.md) | 发布、覆盖率、10 分制、过滤 |
| [财报与同行](domain/finance.md) | FIN-01 至 04 | [验收场景](../openspec/specs/finance/spec.md) | 可用报告期、计分、降级 |
| [历史验证](domain/validation.md) | VAL-01 至 03 | [验收场景](../openspec/specs/validation/spec.md) | 冻结、结算、配对统计 |

## 复用已有方案

- [模型与行情安全运行说明](standards/ai-security.md) 包含外部配置、换钥、预算、审计、入口 QPS、熔断和故障处理。

- [架构决策索引](adr/README.md) 按规则编号追溯技术取舍、代码证据和复审条件。
- [工程资产入口](engineering/README.md) 按开发任务查手册、复制模板、回放离线样本。新增财报同行指标的示例串联了从口径评审到页面验证的步骤。

## 一次变更如何落地

1. 用 [术语表](domain/glossary.md) 和 [工程架构](architecture.md) 对齐输入、责任模块和输出。查 [原始文档对照](baseline.md) 了解方案与实际差异。
2. 按 [总规范](../AGENTS.md)、[后端规范](../src/AGENTS.md)、[前端规范](../signaldeck-front/AGENTS.md) 确定范围。使用 [OpenSpec 手册](standards/openspec.md) 和 [变更清单](standards/change-template.md) 记录要保留、修改和新增的规则。
3. 先列验收样本，再改实现与测试。按 [验证清单](standards/verification.md) 检查。交付时在对应领域页更新规则、理由和测试链接。编号保持稳定，废弃项注明替代编号。
4. 当前行为由实现与可复现用例核对。已批准的目标若尚未实现，单独标注为待实施。新旧口径并存时标出适用版本，历史试算不随新规则重写。

例如修改“综合榜最低分”，先查 FIN-03，再查 SEL-04 的技术过滤、SEL-01 的版本冻结与 VAL-01 的留档。同步核对详情可取性、AI 解读证据、页面提示和历史批次。技术榜仅为达到一定技术分的样本保留详情 K 线，降低门槛时需重新检查这一前提。

主规格存放在 [openspec/specs](../openspec/specs/)，待实施行为存放在 [活动变更](../openspec/changes/)。归档后运行 `node tools/openspec/check.mjs`。当前为本地检查，未增加 CI 阻断条件。
