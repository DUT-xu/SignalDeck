# SignalDeck OpenSpec 工作手册

项目采用 [OpenSpec](https://github.com/Fission-AI/OpenSpec) 的 spec-driven 流程。工具安装到 tools/openspec，仓库根目录作为工作目录。主规格用于验收当前行为，领域页解释术语、推导和证据。未归档的目标只写入 openspec/changes/ 下的对应变更。

## 第一次使用

使用 Node 24。在项目根目录的 PowerShell 运行。已有依赖可跳过第一行。以下 PATH 和遥测设置仅对当前终端有效。

```powershell
npm.cmd ci --prefix tools/openspec --ignore-scripts --no-audit --no-fund
$env:PATH = "$(Resolve-Path tools/openspec/node_modules/.bin);$env:PATH"
$env:OPENSPEC_TELEMETRY = '0'
openspec.cmd --version
openspec.cmd list --specs
openspec.cmd list
node tools/openspec/check.mjs
```

无需重新 init。独立脚本 check.mjs 直接调用锁定的 CLI，不依赖 PATH。其他平台可从根目录使用 tools/openspec/node_modules/.bin/openspec。若 Windows 当前终端有其他 OpenSpec 版本，可直接使用 .\tools\openspec\node_modules\.bin\openspec.cmd。

## 从需求到归档

| 阶段 | 文件或操作 | 验收点 |
|---|---|---|
| 查现状 | openspec/specs/领域名/spec.md 和 docs/domain/领域名.md | 查完整编号、场景、真实调用和测试 |
| 提议 | proposal.md | 为什么、修改哪些能力、不做什么、影响范围 |
| 差量 | specs/领域名/spec.md | 新增用 ADDED，修改用 MODIFIED，移除用 REMOVED |
| 设计 | design.md | 数据与接口、权限、成本、迁移和回滚，遵循用户明确的审阅节点 |
| 实现 | tasks.md | 每项可检验，按完成事实逐个打勾，记录未覆盖项 |
| 合并 | 归档并检查 | 核对主规格差异，更新领域说明与测试索引，保留历史资料 |

示例仅供下一次真实需求使用。不要为练习在主工作区留下进行中的变更。

```powershell
openspec.cmd show watchlist --type spec
openspec.cmd new change add-watchlist-groups
openspec.cmd status --change add-watchlist-groups
openspec.cmd instructions proposal --change add-watchlist-groups
```

按 status 依次取 specs、design、tasks 的 instructions，填写生成目标。命令提供结构和上下文，内容需要结合实际需求撰写。写完先严格校验差量。执行 [项目回归清单](verification.md) 并记录证据。完成验收后再归档。默认归档会更新主规格，归档前后各核对一次变更范围。若提前同步过规格，先检查主规格差异，避免重复合并。

```powershell
openspec.cmd validate add-watchlist-groups --type change --strict
openspec.cmd status --change add-watchlist-groups
# 仅在验收完成、任务已核对后执行以下命令
openspec.cmd archive add-watchlist-groups
node tools/openspec/check.mjs
openspec.cmd validate --archived --strict --no-interactive
openspec.cmd list
```

## 编写约定

- 保留英文结构标题，正文中文。每个主规格含 Purpose 与 Requirements。每个 Requirement 标题以领域编号开头，正文含 SHALL 或 MUST。每条要求至少一个四级 Scenario，给出 WHEN 与 THEN。具体例子见 [WATCH-03](../../openspec/specs/watchlist/spec.md)。
- 修改时保留完整原标题和继续有效的全部场景。只写一句差异会使归档丢失原内容。删除说明 Reason 和 Migration。相同编号只属于一个领域，废弃编号移至历史说明，不再作为现行二级规则标题。
- 保持单层目录，一个领域对应一个同名 Markdown 和一个规格目录。新增或移除编号先在提案记录，合并时同步领域页，再运行编号检查。进行中的变更用单项 validate 校验。脚本核对格式、编号唯一性、归属及覆盖，不能自动判断语义或代替业务测试。
- Codex 通过项目 .agents/skills 发现官方技能。新会话中可使用 openspec-explore 探索，openspec-propose 起草，openspec-update-change 修订，openspec-apply-change 实施，openspec-archive-change 归档。openspec-sync-specs 适用于需要提前同步的情况。先确认当前会话已加载技能，CLI 可独立使用。
