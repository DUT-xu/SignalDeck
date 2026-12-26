## 1. 工程接入

- [x] 1.1 固定 CLI 并安装项目级 Codex 集成，核对 openspec --version 为 2.4.2，list --json 指向当前仓库。
- [x] 1.2 编写中文配置与开发指引，使用 instructions proposal 确认加载项目规则。

## 2. 规格登记

- [x] 2.1 对照领域页编写 8 份新增规格，逐项核对 28 个编号和 69 个场景。
- [x] 2.2 运行 validate baseline-signaldeck --strict，确认差量有效。提供归档后可复用的领域对应检查脚本。

## 3. 回归

- [x] 3.1 执行前端 npm run check。70 个测试通过，类型检查与构建成功，保留图表分包体积提示。
- [x] 3.2 根据 docs/standards/verification.md 离线执行 8 个后端测试类。35 项通过，无失败或跳过。未访问真实行情或模型服务。
