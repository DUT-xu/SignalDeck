## 1. 入口保护

- [x] 1.1 安装五组固定 QPS 规则，校验配置，隔离开关并保留其他规则。
- [x] 1.2 按 MVC 匹配模板分组，处理 JSON、SSE 与图片拒绝，保留现有限制。

## 2. 验证与交付

- [x] 2.1 用 Sentinel 与 MockMvc 验证阈值、恢复、分组、协议与原有检查顺序。
- [x] 2.2 同步领域规则、运行说明、架构决策和测试清单，执行隔离打包、凭据扫描与严格规格校验。

## 2026-12-27 验证记录

- 仓库 OpenSpec CLI 的 validate protect-request-traffic --strict --no-interactive 通过。主规格归档范围为 account、ai、market、news。
- 按 docs/standards/verification.md 的离线 Maven package 命令运行 20 个类，84 项通过，0 失败、0 跳过。新增 6 项。真实 Sentinel 规则验证阈值、恢复和隔离。MockMvc 在测试中对目标组注入零容量规则，稳定复现超限，不依赖压测。测试使用临时 H2、固定样本和本机 HTTP 模拟，上游不使用真实凭据。
- signaldeck-front 下 npm.cmd run check 通过，含 71 项测试、ESLint、类型检查、Vite 生产构建。存在分包大小提示。根目录 node --test tools/engineering/examples.test.mjs 通过 8 项。
- 按 docs/standards/ai-security.md 运行凭据扫描器自测、工作区、索引与两份产物扫描，均无发现。未改生产配置、数据库和前端代码。未连接生产服务、执行真实负载测试或部署。
