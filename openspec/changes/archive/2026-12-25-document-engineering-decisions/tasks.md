## 1. 架构与工程资产

- [x] 1.1 逐条核对十项 ADR 的实现证据、权衡和复审条件。
- [x] 1.2 提供六类工程实践、可复制模板和跨领域样例，更新知识入口。
- [x] 1.3 运行独立资产检查，验证编号、引用与离线样本。

## 2. 回归与归档

- [x] 2.1 执行前端 npm run check 及验证清单的八个后端测试类，记录结果。
- [x] 2.2 对比业务文件摘要，严格校验本次变更。归档后检查主规格与活动列表。

## 自测记录

- node tools/engineering/check.mjs 通过。10 份回溯 ADR、6 份手册、7 份模板，211 处本地引用可达。跨领域编号按所属主规格和领域页分别核对。
- node --test tools/engineering/examples.test.mjs 通过 8 项。合成输入直接调用现有 TypeScript 函数，无远程请求。
- 使用前端现有 vue/compiler-sfc 编译组件示例的脚本、内联模板和样式。用内存 SQLite 合成表验证只读 SELECT 可查出重复名额、越界、空名额和重复代码，排除有效记录与已取消记录。不推断 MySQL 锁行为。
- signaldeck-front 下 npm.cmd run check 通过。ESLint、70 个测试、类型检查和生产构建成功，图表分包 519.45 kB，仍有体积提示。
- 根目录按 docs/standards/verification.md 运行 Maven 离线测试。IndustrySelectionTest、StrategyValidationTest、FinancialFactsTest、WatchlistServiceTest、MarketServiceTest、AnalysisTest、TopicImagesTest、MarketControllerTest 共 35 项，失败、错误、跳过均为 0。
- 对比根目录文件及 src、doc、.github、.mvn、前端根文件与 src、tests、public。排除 AGENTS.md、根级日志和构建输出，187 个文件的路径与内容汇总 SHA-256 前后一致，值为 E1C3FB1025E0DB9D2F1B567DDF0D34EE6ED3D4943C6201B3E7C4C855B81E9881。
- 未执行真实上游、线上数据库、真实模型或浏览器视觉回归。变更声明 skip_specs，归档时保留主规格。
