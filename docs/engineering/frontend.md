# Vue 页面与设计体系

复用 [组件骨架](templates/component.md)。现有页面主题由 [style.css](../../signaldeck-front/src/style.css) 与 [market.css](../../signaldeck-front/src/market.css) 定义。以 .market 和 .market.dark 的变量为准，不另建平行色板。

| 场景 | 现有变量或入口 | 设计约束 |
|---|---|---|
| 页面与面板 | --paper、--surface、--border | 容器内复用卡片边界。切页保留 scrollbar-gutter，避免顶部导航横移 |
| 文案与数字 | --ink、--muted、tabular-nums | 主值与时间分层，按单位对齐。0 正常显示，未知显示 — |
| 选中与提示 | --blue、--soft、--warning | 选中同时提供文字、边界或 aria-pressed，预警不借涨跌色表达 |
| 涨跌与均线 | --up、--down、--ma5、--ma10、--ma20、--ma60 | 红涨绿跌，金额带单位，量柱按本周期开收比较。数值或符号同时表达方向 |

## 组件选择与生命周期

- 上市市场标签复用 [BoardBadge](../../signaldeck-front/src/BoardBadge.vue)，缩略走势复用 [TrendLine](../../signaldeck-front/src/TrendLine.vue)。行业名称与上市标签分列，长名称保留可访问全称。
- 主图复用 [Chart](../../signaldeck-front/src/Chart.vue)，技术分析周期定位复用 [AnalysisChart](../../signaldeck-front/src/AnalysisChart.vue)。挂载后初始化，容器变化时 resize，卸载时断开 ResizeObserver 并 dispose。主题更改同步更新 Canvas 色值。数据切换预留高度，不让旧图冒充新标的。
- 在 [useMarket](../../signaldeck-front/src/useMarket.ts) 或对应组合函数协调请求。切换标的 A 到 B 时中断 A 并在更新前确认请求仍有效。选股页复用 [selectionTiming](../../signaldeck-front/src/selectionTiming.ts) 区分旧榜时间和检查时间。
- 使用真实 button、可访问名称与可见焦点。图表之外保留文字摘要，不能只通过悬停获得关键数值。动画尊重减少动态效果设置。

## 页面验收表

| 操作 | 检查 |
|---|---|
| 1440 × 960 与 390 × 844 各切浅、深主题 | 标题和操作不遮挡，图表宽度随容器变化，横向滚动限制在必要表格内 |
| 切换行情、自选、资讯、AI 洞察 | 导航位置不跳动，卸载后无旧请求更新 |
| 依次模拟首次加载、成功、空、失败、陈旧数据 | 区分空列表与失败，旧值标实际来源时间，重试可用 |
| 快速切股、最大化、还原、键盘操作 | 保持列表位置与选中态一致，焦点可见，图表不拉伸 |
| 跳过打字、停止、离开页面后返回 | 旧文本不串入下一次，网络中断不展示已完成 |

这是可复用验收表，实际执行后在变更记录附视口、测试数据和结果。
