## Why

所有业务页面共用 #/home 或 #/preview，导航只存在于内存。浏览器重新加载后用户会被带回行情，资讯和 AI 洞察子页位置丢失。

## What Changes

同一浏览器历史条目刷新时恢复主导航、AI 洞察子页和资讯栏目。保留会话校验和预览隔离，不自动恢复弹窗、重发生成请求或保存业务数据。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- account: AUTH-05 刷新恢复导航。

## Impact

前端导航初始化、行情轮询、资讯栏目与测试。不增加依赖，不改后端或现有地址。
