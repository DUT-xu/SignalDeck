## ADDED Requirements

### Requirement: AI-12 生成入口共享流控

系统 SHALL 将个股技术分析和板块解读计入同一入口 QPS 资源，在访问业务缓存、账本或模型前执行检查。

#### Scenario: 两个入口共享额度

- **WHEN** 两个入口合计达到实例阈值，新的生成请求通过来源与账号检查
- **THEN** 返回既有 SSE failure 终态，不执行生成和 Token 预留，不打断正在进行的流
