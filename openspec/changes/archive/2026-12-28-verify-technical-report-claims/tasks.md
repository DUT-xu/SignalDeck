## 1. 技术报告

- [x] 1.1 用行情样本复现表述误判，修正提示和核验，覆盖反例。
- [x] 1.2 增加固定分类日志和系统摘要，验证未通过的正文不会展示。

## 2. 验收

- [x] 2.1 完成离线流式验证、相关业务回归及严格校验，同步规则和排查说明。

## 验证记录

- 修改前单独执行 ReportSecurityTest#bindsSeparatedValuesAndChecksEveryAverage，在空格分隔的 MA5、MA10、RSI14 样本上复现误拒。截图没有原始回答，无法确定历史拒绝的具体句子。
- 修改后按 docs/standards/verification.md 的离线 Maven 命令执行 21 类 92 项测试和 package，全部通过。AnalysisTest 使用本机流式 HTTP、真实客户端和 Spring SSE，五节按序发布，拆包数字保持完整。ReportSecurityTest 覆盖误判反例、首段和中途降级、固定分类日志及系统摘要。
- `node --test signaldeck-front/tests/analysisStream.test.js signaldeck-front/tests/typewriter.test.js tools/engineering/examples.test.mjs` 19 项通过。工作区与两个 jar 运行 `python -B tools/security/check.py` 均无发现。差量严格校验通过。
- 未使用真实模型、外部行情或业务数据库，未重启运行中的应用。
