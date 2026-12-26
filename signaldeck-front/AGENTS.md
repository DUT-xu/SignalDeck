# 前端约定

先读 [项目总规范](../AGENTS.md)。命令在本目录运行，环境与脚本见 [README](README.md)。

- 使用 Vue 3、TypeScript 严格模式和 script setup lang="ts"。类型放 src/types 或所属模块，用 import type。Node 测试直接加载的运行时相对导入写明 .ts。保持 noUncheckedIndexedAccess，优先收窄空值，避免用 any 或断言掩盖缺失状态。
- 复用 src/api.ts 和相应组合函数。接口变化同时检查 src/types、tests/api.contract.ts 和后端返回对象。用户 ID、版本、游标等沿现有契约传递，不擅自转成数字。
- 切换股票、板块、账号或卸载时中止过期请求、定时器和观察器。旧请求不能覆盖新选择。AI 输出沿用 analysisStream.ts 与 useTypewriter.ts，区分服务端完成、显示结束和用户停止。
- 复用 style.css、market.css 的主题变量、图标及现有图表组件。保持顶部导航位置、红涨绿跌、平盘和缺失态。列表切换时保留布局和滚动位置，图表跟随容器尺寸变化。交互控件保留键盘操作、焦点与可访问名称。
- 页面改动核对桌面和窄屏、浅色和深色，覆盖加载中、空数据、错误、过期和正常状态。检查预览模式与登录模式。避免将模型供应商名作为前台标题或暴露内部报错。
- 代码改动执行 npm run check。涉及交互时按 [验证清单](../docs/standards/verification.md) 补充浏览器测试，静态检查不能代替页面验证。
