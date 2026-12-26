# ai Spec Delta

## Purpose

明确技术分析和选股解读各自可用的证据、输入与输出限制，区分生成进度和用户阅读进度，确保失败提示不冒充完整分析。 领域依据见 docs/domain/ai.md。

## ADDED Requirements

### Requirement: AI-01 个股技术分析

系统 SHALL 仅对选定 A 股接受 overview、volume、levels、risk 预设方向，拒绝非 null 的 question。日周月分别回查 330 日、3 年、8 年前复权历史，跳过未完成记录，快照按未复权口径单列。

#### Scenario: 自由输入

- **WHEN** 合法代码配合空字符串 question 或未知 focus
- **THEN** 返回 unsupported，不拉取技术事实

#### Scenario: 周期不全

- **WHEN** 日线可用，月线或快照取数失败
- **THEN** 保留可用周期，不编造缺失指标

#### Scenario: 缺日线

- **WHEN** 无法取得必需的日线
- **THEN** 停止生成，不输出完整报告

### Requirement: AI-02 板块选股解读

系统 SHALL 按已发布批次、代码、榜单类型核对候选，依据冻结数据解释已有排名，按批次、股票与提示词版本缓存。综合解读须有财报证据，模型不改变分数。

#### Scenario: 重用证据

- **WHEN** 相同批次和代码命中对应版本且通过核验的解读
- **THEN** 直接返回已核验解读，不重复生成

#### Scenario: 解读失败

- **WHEN** 生成结果未通过证据核验
- **THEN** 明确降级，原评分与风险保持可见

### Requirement: AI-03 流生命周期

系统 SHALL 按 POST SSE 事件边界解码，区分 delta、done、failure、unsupported、fallback，独立维护逐字展示。切换标的时隔离旧流。

#### Scenario: 中文拆包

- **WHEN** 一个中文字符及事件跨多个网络包
- **THEN** 还原完整正文，不重复或丢失字符

#### Scenario: 流提前结束

- **WHEN** 收到 delta 后没有任何终止事件就断开
- **THEN** 标记不完整，不能显示已完成

#### Scenario: 切换股票

- **WHEN** 用户切换标的后原响应继续返回
- **THEN** 新标的页面不显示原股票的后续文字

### Requirement: AI-04 用量与内容边界

系统 SHALL 对生成请求实行账号和实例配额，默认账号单并发、每分钟 3 次、上海自然日 30 次、实例并发 4 和日上限 500。准入后失败也计次。规范化检查输入与跨分片输出，不向模型发送账号、备注或自选列表。

#### Scenario: 重复请求

- **WHEN** 同一账号已有正在执行的生成请求
- **THEN** 拒绝新的生成，不重复调用模型

#### Scenario: 跨分片命中

- **WHEN** 被拦截词分布在相邻输出分片
- **THEN** 停止输出并报告内容检查失败
