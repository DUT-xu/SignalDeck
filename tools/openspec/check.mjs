import { execFileSync } from 'node:child_process'
import { readFileSync, readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'

const root = fileURLToPath(new URL('../../', import.meta.url))
const cli = fileURLToPath(new URL('./node_modules/@fission-ai/openspec/bin/openspec.js', import.meta.url))
const run = (...args) => execFileSync(process.execPath, [cli, ...args], {
  cwd: root, encoding: 'utf8', env: { ...process.env, OPENSPEC_TELEMETRY: '0' },
  stdio: ['ignore', 'pipe', 'inherit'],
})

// Validate active changes too. Compare the domain index only with effective specs.
process.stdout.write(run('validate', '--all', '--strict', '--no-interactive'))
const domain = join(root, 'docs/domain')
const specs = join(root, 'openspec/specs')
const expected = new Map()
const found = new Map()
function add(map, id, area) {
  if (map.has(id)) throw new Error('重复规则 ' + id + '，见 ' + map.get(id) + ' 和 ' + area)
  map.set(id, area)
}

for (const file of readdirSync(domain)) {
  if (!file.endsWith('.md') || file === 'glossary.md') continue
  const source = readFileSync(join(domain, file), 'utf8')
  const ids = [...source.matchAll(/^## ([A-Z]+-\d{2,})\s+/gm)]
  if (!ids.length) throw new Error(file + ' 缺少规则编号')
  for (const [, id] of ids) add(expected, id, file.slice(0, -3))
}

let scenarios = 0
for (const area of readdirSync(specs, { withFileTypes: true })) {
  if (!area.isDirectory()) continue
  const source = readFileSync(join(specs, area.name, 'spec.md'), 'utf8')
  const requirements = source.split(/^### Requirement: +/gm).slice(1)
  if (!requirements.length) throw new Error(area.name + ' 没有有效要求')
  for (const requirement of requirements) {
    const id = requirement.match(/^([A-Z]+-\d{2,})\s+/)?.[1]
    if (!id || expected.get(id) !== area.name) {
      throw new Error(area.name + ' 缺编号、无对应领域规则或领域不匹配 ' + requirement.split('\n')[0])
    }
    add(found, id, area.name)
    const count = requirement.match(/^#### Scenario: +\S/gm)?.length ?? 0
    if (!count) throw new Error(id + ' 缺少验收场景')
    scenarios += count
  }
}
const missing = [...expected.keys()].filter(id => !found.has(id))
if (missing.length || !found.size) throw new Error('主规格缺少规则 ' + missing.join(', '))
console.log('领域对应检查通过', new Set(found.values()).size, '个领域', found.size, '条要求', scenarios, '个场景')
