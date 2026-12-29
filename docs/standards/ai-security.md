# 模型与行情调用的安全运行说明

适用于 AUTH-03、AI-04 至 AI-06。执行者先查 [ADR-011](../adr/011-ai-budget.md)。

## 首次部署及换钥

1. 把此前进入 Git 的两项密钥视为已暴露。在供应商控制台核验用量、账单及异常来源，尽快撤销旧值。替换时使用独立最小权限凭据并核对旧值已失效。供应商支持时设置消费限额及告警。
2. 从项目根目录启动。Spring Boot 自动读取忽略目录 config 下的 application.yml 和对应活动配置。开发机原数据库及本地设置保留在此。生产环境独立提供数据源及凭据，不复制开发配置。数据库仍需要现有用户及业务表。端口可用 SERVER_PORT 指定，接口前缀 /api。
3. 通过进程环境注入 DEEPSEEK_API_KEY、FUYAO_API_KEY，显式设置 AI_ENABLED、FUYAO_ENABLED 和需要的 SELECTION_ENABLED。包内默认关闭。启用前核对模型、计费及预算。仅启用所需模块。换钥后删除本机外置配置中的旧值，避免环境变量撤销后回退。禁止写入启动参数或提交到前端。限制配置及账本目录为服务账号可读写。
4. 检查分支、标签、历史构建、分发包与镜像。轮换后由仓库管理员协调历史清理，备份未发布工作并通知协作者重新同步。删除当前文件或重建 JAR 无法撤销已复制凭据。未授权时不重写共享历史。
5. 代理部署保持应用端口仅对可信代理开放。默认采用容器连接地址，不信任客户端的转发头。经 Vite 或反向代理访问可能共享额度。恢复真实 IP 前，先由可信入口覆盖转发头并限制直连，在隔离环境验证容器配置。

## 参数与运行语义

| Spring 属性 | 默认 | 说明 |
|---|---|---|
| security.registration.ip-minute、ip-day、global-minute | 3、10、60 | 按来源滚动分钟、来源上海自然日、实例滚动分钟计注册尝试 |
| security.ai.ip-minute、ip-day、account-minute | 10、100、10 | 两条 AI 接口共用，含缓存读取与无效请求 |
| ai.deepseek.per-minute、per-day、global-per-day、concurrency | 3、30、500、4 | 仅生成准入，单用户另限一个进行中请求 |
| security.ai.account-tokens、global-tokens | 50000、1000000 | 上海自然日，含处理中请求 |
| security.ai.input-reserve、ai.deepseek.max-tokens | 8192、1400 | 每次先占 9592。输入按 UTF-8 字节保守约束，含固定提示与协议预留 3072 |
| security.ai.daily-yuan | 0 | 金额上限默认关闭。设置正数时须同时填写下面两项 |
| security.ai.input-yuan-per-million、output-yuan-per-million | 0、0 | 每百万输入、输出 Token 的人民币单价。建议按供应商可能收取的最高适用单价配置 |
| security.ai.ledger-path | ./.signaldeck/usage | H2 本地文件前缀，生产建议指定私有持久卷的绝对路径 |

分钟和 IP 计数在内存，重启重置。生成日次数与 Token 用量持久化，不同实例不会共享。全局 Token 或估算金额含本次预留达到 80% 时每日写一次警告，超过上限拒绝预留。金额以微元向上取整，实际用量按 SDK 回报的输入和输出计算。更换单价只影响新结算，建议在上海日界切换。估算不含供应商外部调用，最终以账单为准。

## 审计与异常

首次生成时建立 ai_usage，记录随机请求号、内部账号 ID、操作类型、开始与结束毫秒时间、上海记账日期、终态、是否估算、输入与输出 Token 和估算微元。仅供授权运维使用。默认持续保存，按实际留存要求安排备份和清理，不删除当日或未结算记录。不得通过公网暴露 H2 控制台。

服务停止后，可在受控环境使用同版本 H2 只读核对汇总。不要复制运行中的数据库文件。

```sql
SELECT usage_day, operation, outcome, estimated, COUNT(*) AS calls,
       SUM(input_tokens) AS input_total, SUM(output_tokens) AS output_total,
       SUM(cost_micros) AS estimated_micros
FROM ai_usage
GROUP BY usage_day, operation, outcome, estimated;
```

- 预留失败时不调用模型。先查权限、磁盘、文件锁及预算。保留原文件，禁止通过改路径或删库恢复额度。
- 已准入但尚未调度模型的失败保留次数，Token 归零。发出后缺用量、断开或进程中断按预留处理。RESERVED 表示处理中或未结算。模型已返回用量时即使内容核验未通过也按实际记录。
- 回滚前关闭生成，保留账本和外部凭据，避免旧程序重新带入配置。详情见 [回归清单](verification.md)。

## 入口 QPS

每个实例分别统计下表五个资源。配置前缀为 `signaldeck.sentinel.flow.`，资源前缀为 `signaldeck.entry.`。启动时读取正整数 QPS。默认值预留了并发登录、行情轮询和封面并发加载空间，生产环境应根据容量验证调整。

| 配置后缀 | 默认 QPS | 资源后缀 | 涵盖请求（省略 /api） |
|---|---:|---|---|
| register-qps | 5 | register | POST /user/register |
| login-qps | 20 | login | POST /user/login，不含会话读取和退出 |
| ai-qps | 10 | ai | POST /ai/technical 与 /selection/explain，包括解读缓存查询 |
| market-qps | 100 | market | /market 下除资讯外的行情查询 |
| news-qps | 60 | news | /market/news、/market/news/detail 与 /market/news/cover |

原有来源和账号入口检查先执行。已被 RequestGate 拒绝的请求不占用实例 QPS。通过后即使组限流拒绝，入口尝试仍计数，生成次数和 Token 不扣。按 Spring 匹配模板分组，不记录请求参数，预检和异步再分派不重复计次。普通接口返回 HTTP 200、业务码 42900，AI 返回 failure 事件，图片返回 HTTP 429 空响应，均禁止缓存。不会自动重试。

可在外部配置设置 `signaldeck.sentinel.flow.enabled=false` 并重启，单独关闭入口保护。总开关 `signaldeck.sentinel.enabled=false` 同时关闭入口 QPS 与出站熔断。两种情况都保留原有业务限额和鉴权。排查时先看每组资源的通过和阻断数，再看来源限制和下游异常。详见 [ADR-016](../adr/016-entry-flow.md)。

## 上游故障与熔断

Sentinel Core 的保护开关独立于供应商开关。启用保护不会开启外部服务。下列 Spring 配置在启动时读取，不需要外部控制台。

| 配置 | 默认值 | 含义 |
|---|---|---|
| `signaldeck.sentinel.enabled` | true | 同时控制五组入口流控和六个上游熔断资源 |
| `signaldeck.sentinel.interval-ms` | 60000 | 单个资源的统计窗口，毫秒 |
| `signaldeck.sentinel.min-requests` | 5 | 允许判断异常比例的最少样本数 |
| `signaldeck.sentinel.error-ratio` | 0.5 | 默认超过 50% 才触发，配置 1 表示全部失败才触发 |
| `signaldeck.sentinel.open-seconds` | 30 | 熔断后等待的秒数 |

以默认配置为例，窗口内前 5 次有 3 次异常，随后 30 秒拒绝该资源的新请求。到期后由下一次请求探测，探测进行中拒绝其他请求。探测异常重新等待，无异常退出恢复。没有后台探测和自动重试。规则和统计只在本 JVM 生效，重启会丢失保护状态，不清除 H2 账本。

排障先区分用户限额、预算、同花顺共享冷却、单接口权限暂停与熔断。查看 Sentinel 本机指标中固定资源 `signaldeck.deepseek.generate` 或 `signaldeck.fuyao.` 加 snapshot、history、reference、finance、news 的异常数和阻断数。可用 JVM 参数 `-Dcsp.sentinel.log.dir=目录` 指定可写的受限日志目录。无需记录请求正文或供应商错误原文。计数边界见 [ADR-015](../adr/015-upstream-circuit.md)。

回退时在外部配置设置 `signaldeck.sentinel.enabled=false` 并重启。原有入口限制、生成并发、账本、审核、同花顺冷却和行情时效仍生效。调整阈值后用回环服务重新验证，避免以真实调用压测。

## AI 输入审核排查

在服务端按 `AI input rejected` 检索。业务为 TECHNICAL（个股）、SELECTION（技术榜）或 FINANCE（综合榜）。页面只显示通用提示。

| 阶段 | 原因与排查方向 |
| --- | --- |
| REQUEST | INVALID_REQUEST 表示检查请求体大小、字段类型和标识格式 |
| PRESET | UNSUPPORTED_PROMPT 表示自由提问或不支持的预设 |
| FACTS | INVALID_FACTS 表示检查受控指标的类型、单位、日期及证据归属 |
| PRESET、FACTS 或 DISPATCH | PRIVATE_DATA、SENSITIVE_WORD、UNSAFE_CONTENT 分别表示隐私、词库或危险内容命中 |
| DISPATCH | INPUT_TOO_LARGE 表示原始模型入参超出预算。REVIEWER_DENIED、REVIEWER_ERROR 分别表示附加审核器拒绝或执行异常 |

用合成样本复现。禁止打印命中片段、原始请求、股票标识、批次、用户标识、数值或异常详情。本地拒绝不计为上游故障。已预留且未派发时按零 Token 结算，生成次数规则不变。

## 技术报告输出核验排查

出现系统摘要时检索 `AI report rejected`。日志只含固定业务类型、章节标题和首个失败原因。已发出的章节和图表保留，未核验文字不展示。系统不会为修补回答自动重试。

| 原因 | 用合成数据复核 |
| --- | --- |
| UNSOURCED | 是否引用技术报告以外的数据或复权口径 |
| DATE_MISMATCH | 是否混用周期截止日与高低点日期 |
| AMBIGUOUS_NUMBER | 均线等指标名与读数是否缺少分隔 |
| VALUE_OR_UNIT | 核对同周期指标、符号、单位换算与舍入精度 |
| SIGNAL | 核对均线相对位置、量能方向、假设条件及前期证据 |
| UNBOUND_NUMBER | 是否存在没有明确指标或当前周期缺少依据的数字 |

## 提交与构建检查

在根目录使用 Python 3 标准库执行。扫描器只报告文件和类别。索引检查包含所有已跟踪内容，默认检查工作区可提交文件。压缩包扫描应用资源，跳过第三方依赖。规则覆盖本机文件名、服务密钥特征、私钥头和部分配置明文，不扫描历史，不能识别所有凭据格式。

```powershell
python -B tools/security/test_check.py
python -B tools/security/check.py --index
python -B tools/security/check.py target/SignalDeck-0.0.1-SNAPSHOT.jar target/SignalDeck-0.0.1-SNAPSHOT.jar.original
```

参考 [OWASP 密钥管理](https://cheatsheetseries.owasp.org/cheatsheets/Secrets_Management_Cheat_Sheet.html)、[API 资源消耗](https://owasp.org/API-Security/editions/2023/en/0xa4-unrestricted-resource-consumption/) 和 [Spring Boot 外部配置](https://docs.spring.io/spring-boot/reference/features/external-config.html)。
