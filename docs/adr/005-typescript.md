# ADR-005 Vue 严格类型与接口契约检查

状态：现行实现，事后整理。原始决策日期和讨论过程未核实。

关联 [MKT-03](../../openspec/specs/market/spec.md) · [领域说明](../domain/market.md) · [AUTH-01](../../openspec/specs/account/spec.md) · [领域说明](../domain/account.md)

## 背景

同一标的跨行情、选股和 AI 图表复用。时间戳、价格缺口、长 ID、可空快照都容易在模板中被误用。

## 已实现的选择

src 使用 Vue 和 TypeScript，strict 与 noUncheckedIndexedAccess 开启。vue-tsc 同时检查模板和接口正反例，build 先做类型检查。运行时测试由 Node 加载 TS，前端流水线执行 npm run check。

## 取舍分析

相比仅验证打包，类型检查能提前暴露字段漂移。它不能保证外部 JSON 符合声明，长 ID 精度与无效值仍需在运行时校验。构建与测试要求匹配的 Node 环境。

## 复审条件

后端 DTO 频繁变化时评估生成契约。升级 Node 或 ECharts 前验证测试对 TS 文件的直接导入和图表可空值处理。

## 证据与验证

[tsconfig.json](../../signaldeck-front/tsconfig.json) · [api.ts](../../signaldeck-front/src/api.ts) · [api.contract.ts](../../signaldeck-front/tests/api.contract.ts) · [package.json](../../signaldeck-front/package.json) · [frontend.yml](../../.github/workflows/frontend.yml)

运行 npm run check。检查 @ts-expect-error 是否仍能捕获不符合契约的调用。
