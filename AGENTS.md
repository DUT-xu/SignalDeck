# SignalDeck 研发约定

## 接手任务

1. 先读 [知识索引](docs/README.md)，按改动范围查对应规则、实现及测试。后端遵循 [Java 约定](src/AGENTS.md)，前端遵循 [前端约定](signaldeck-front/AGENTS.md)。跨端变更两边都读。
2. 核对工作区已有修改，保留用户未提交内容。问题解答和设计讨论无需改代码。小修直接用相关用例验证。
3. 改变业务口径、表结构、接口或跨端行为时，先按 [OpenSpec 手册](docs/standards/openspec.md) 检查当前规格与活动变更，复用已有能力名。用 [变更清单](docs/standards/change-template.md) 补充提案、差量规格、设计和任务。用户要求先审方案或页面时，按约定的审核节点执行。
4. 发现代码、文档和需求不一致，区分当前行为与目标行为，记录差异及证据。用户已明确的新需求优先。没有确认的产品决策保留为待确认，避免自行改动历史数据、排名或对外承诺。

5. 按任务复用 [工程手册和模板](docs/engineering/README.md)。涉及跨模块技术选择时查 [ADR 索引](docs/adr/README.md)，在设计中引用适用记录。若改变既有决定，补充新记录和替代关系。

## 交付

- 生效行为以 openspec/specs 为验收基线，docs/domain 记录口径解释、实现与测试入口。拟议改动放 openspec/changes，按编号关联。同步更新受影响的类型、测试、SQL 说明和索引。已有设计稿和试算数据保留其原始语境。
- 从根目录运行仓库版 CLI。Windows 用 .\tools\openspec\node_modules\.bin\openspec.cmd，其他平台用 tools/openspec/node_modules/.bin/openspec。技能中的 openspec 命令同样指向它。依赖缺失时按手册安装。变更验收前严格校验，归档后运行 node tools/openspec/check.mjs。
- 执行 [按风险选择的验证](docs/standards/verification.md)，说明实际运行的命令、结果、模拟范围及未验证项。不要将线上接口调用、推送、部署或数据库迁移作为普通自测。
- 行情保留来源时间与缺失状态。历史信号只能使用当时可得的数据。评分由可复算逻辑产生，模型只解释已提供的事实。
- 不在提交、示例、日志或模型输入中泄露密钥、Cookie、账号资料和用户备注。配置示例只写占位符。
