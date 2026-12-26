# SignalDeck 前端

在本目录使用 Node.js 24 和 npm。单元测试通过 Node 直接加载 TypeScript 源文件。

```sh
npm ci
npm run dev
```

开发服务默认地址为 http://127.0.0.1:5173，接口代理指向 http://127.0.0.1:8123，可通过环境变量 `API_TARGET` 调整。

## 提交前检查

运行 `npm run check`，依次执行 ESLint、单元测试、Vue 类型检查和生产构建。任一步失败都会停止后续步骤。修改前端目录或工作流后，GitHub Actions 会在推送和拉取请求时执行同一命令，也可以手动触发。

| 命令 | 用途 |
| --- | --- |
| `npm run lint` | 检查源码、测试和配置，警告也会导致失败 |
| `npm run typecheck:watch` | 在另一个终端持续检查 TypeScript 和 Vue 模板 |
| `npm run typecheck` | 单次检查，包含 `tests/api.contract.ts` 的接口类型约束 |
| `npm test` | 运行 `tests/*.test.js` |
| `npm run build` | 类型检查通过后生成 `dist/` |

Vue 组件使用 `<script setup lang="ts">`，纯类型依赖使用 `import type`。由 Node 测试直接加载的本地运行时模块应写明 `.ts` 扩展名。
