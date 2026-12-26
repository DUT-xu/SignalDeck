# 行业选股 · V1-research

适用范围为单个行业的盘后技术筛选。输入来自当时可查的成分、股票目录、日历及日线。研究分数衡量技术条件匹配程度，不能解释为胜率。当前模型没有资讯打分项。

## SEL-01 批次与可见性

登录后 GET /api/selection/boards 获取目录，GET /api/selection/boards/{code} 可能触发生成。按上海时间 15 时 15 分划分最早可纳入的交易日，再从交易日历取最近 61 日。工作日 15 时 30 分可预热配置中的最多三个不同行业。按行业、交易日、版本识别发布批次，同日已发布结果复用。

目标日 targetDate、榜单日期 published.date、发布时间 publishedAt、准入时刻 cutoffAt 分别展示。READY 表示目标批次可读。GENERATING、BUSY、LOW_COVERAGE、UNAVAILABLE 时可能仍有旧 published，展示其真实日期。withheld 表示未达到发布要求的批次。刷新按钮或预计更新时间均不保证产生新榜。

## SEL-02 样本与发布

- 行业指数日期与 61 个交易日对齐，缺基准停止。成分按完整代码去重。目录或成分名命中风险警示或退市标记计 excluded，身份待核验、缺行或价量校验失败计 missing。
- expected = total − excluded，覆盖率 = scored / expected，分母为零按零。scored 至少 10 且覆盖率至少 90% 才发布。技术风险过滤发生在计分之后，不能再从分母剔除。
- 例：12 只中剔除 1 只，另有 1 只缺数据，10/11 达标。另一个行业若 9 只全部有效，覆盖率虽为 100%，仍因数量不足无法发布。

个股 61 根日线逐日对齐，开高低收、量、额都要求有限且为正，最低价不高于开收两价，最高价不低于开收两价。基准只要求对齐且收盘有效。

## SEL-03 分数复算

按升序以 0 至 60 编号，p 为前复权收盘价。clip 将结果限制在 [0,1]。滑动区间下表均含两端。

| 分项 | 计算 | 满分 |
|---|---|---|
| 趋势 | 最新收盘高于 MA20、MA20 高于 MA60、MA20 高于 5 个交易日前的 MA20，各 1 分 | 3 |
| 相对强度 | r = (p60 / p40 − 1) × 100 − 行业同期涨跌幅，得分 2.5 × clip((r + 10) / 20) | 2.5 |
| 量价配合 | 第 51 至 60 日上涨日成交额占全部成交额的比例 × 1.5，平盘日分子计一半 | 1.5 |
| 流动性 | m 为第 41 至 60 日成交额中位数，单位亿元，得分 clip((m − 0.5) / 4.5) | 1 |
| 回撤控制 | d 为第 41 至 60 日收盘价相对窗口内此前峰值的最大跌幅，百分数，得分 2 × clip((15 − d) / 10) | 2 |

例：趋势三项全中、行业超额 0 个百分点、上涨成交额占 50%、中位数 5 亿元、回撤 10%，原始分 3 + 1.25 + 0.75 + 1 + 1 = 7。

## SEL-04 排名与风险

原始总分降序、回撤升序、代码升序。先定全样本名次，过滤后名次可跳号。收盘高出 MA20 超过 15% 或回撤达到 15% 触发过滤。偏离恰好 15% 只触发偏高风险提示。放量下跌等提示不直接扣分。未过滤且原始分 ≥ 7 的前 5 只入选，允许空榜。禁止用展示舍入分复筛。已发布、无风险过滤且技术分 ≥ 6 的样本随详情保存 K 线。此下限来自 6 × 0.75 + 2.5 = 7，修改权重或候选门槛时需同步检查。综合榜见 [FIN-03](finance.md)。

**核对入口** [生成与落库](../../src/main/java/com/hui/signaldeck/service/impl/IndustrySelection.java) · [评分](../../src/main/java/com/hui/signaldeck/selection/SelectionScore.java) · [预热](../../src/main/java/com/hui/signaldeck/selection/SelectionSchedule.java) · [更新时间](../../signaldeck-front/src/selectionTiming.ts) · [formula / publishAndReload](../../src/test/java/com/hui/signaldeck/service/impl/IndustrySelectionTest.java) · [时间状态测试](../../signaldeck-front/tests/selectionTiming.test.js)。
