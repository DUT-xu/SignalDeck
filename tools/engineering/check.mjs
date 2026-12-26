// 检查可追溯性。语义与选型理由仍需在评审时对照实现。
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))
const read = path => readFileSync(resolve(root, path), 'utf8').replaceAll('\r\n', '\n')
const list = dir => readdirSync(resolve(root, dir)).filter(file => file.endsWith('.md'))
const errors = []
const requireThat = (ok, message) => { if (!ok) errors.push(message) }
const rules = text => text.match(/\b[A-Z]+-\d{2}\b/g) ?? []
const links = text => [...text.matchAll(/\[([^\]\n]+)\]\(([^)\n]+)\)/g)]

const adr = 'docs/adr'
const assets = 'docs/engineering'
const index = read(adr + '/README.md')
const guide = read(assets + '/README.md')
const records = list(adr).filter(file => file !== 'README.md')
const guides = list(assets).filter(file => file !== 'README.md')
const templates = list(assets + '/templates').map(file => 'templates/' + file)
const entries = ['AGENTS.md', 'docs/README.md', 'docs/standards/change-template.md',
  'docs/standards/verification.md', adr + '/README.md', assets + '/README.md',
  ...records.map(file => adr + '/' + file), ...[...guides, ...templates].map(file => assets + '/' + file)]

let count = 0
for (const file of entries) {
  for (const [, , target] of links(read(file))) {
    if (/^(?:https?:|mailto:|#)/i.test(target)) continue
    const path = resolve(root, dirname(file), decodeURIComponent(target.split('#')[0]))
    requireThat(existsSync(path), file + ' 缺失引用 ' + target)
    count++
  }
}
for (const file of [...guides, ...templates]) {
  requireThat(guide.includes('](' + file + ')'), file + ' 未列入工程入口')
  requireThat(read(assets + '/' + file).trim().length > 0, file + ' 为空')
}
const ids = new Set()
for (const file of records) {
  const body = read(adr + '/' + file)
  const number = file.match(/^(\d{3})-[a-z0-9-]+\.md$/)?.[1]
  const id = 'ADR-' + number
  requireThat(number && !ids.has(id) && body.startsWith('# ' + id + ' '), file + ' 编号或标题异常')
  ids.add(id)
  const rows = index.split('\n').filter(line => line.includes('[' + id + ']'))
  requireThat(rows.length === 1 && rows[0].includes('](./' + file + ')'), file + ' 索引不唯一或文件不符')
  requireThat(/^状态：\S/m.test(body), file + ' 缺状态')
  for (const heading of ['背景', '已实现的选择', '取舍分析', '复审条件', '证据与验证']) {
    const section = body.split('\n## ' + heading + '\n')[1]?.split('\n## ')[0]
    requireThat(section?.trim(), file + ' 缺少内容 ' + heading)
  }
  const evidence = links(body.split('\n## 证据与验证\n')[1] ?? '').map(match => match[2])
  requireThat(evidence.some(path => /\/(src\/main|signaldeck-front\/src)\//.test(path)), file + ' 缺实现证据')
  requireThat(evidence.some(path => /\/(src\/test|signaldeck-front\/tests)\//.test(path)), file + ' 缺测试证据')

  const related = body.split('\n').find(line => line.startsWith('关联 ')) ?? ''
  const expected = rules(related)
  requireThat(expected.length && expected.join() === rules(rows[0] ?? '').join(), file + ' 规则与索引不一致')
  const checked = []
  for (const [, label, target] of links(related)) {
    const domain = target.match(/^\.\.\/\.\.\/openspec\/specs\/([\w-]+)\/spec\.md$/)?.[1]
    if (!domain) continue
    const spec = read('openspec/specs/' + domain + '/spec.md')
    const knowledge = read('docs/domain/' + domain + '.md')
    requireThat(related.includes('](../domain/' + domain + '.md)'), file + ' 缺少领域链接 ' + domain)
    for (const rule of rules(label)) {
      requireThat(spec.includes('### Requirement: ' + rule + ' ') && knowledge.includes('## ' + rule + ' '),
        file + ' 规则归属不符 ' + rule)
      checked.push(rule)
    }
  }
  requireThat(checked.join() === expected.join(), file + ' 规则未关联主规格')
}
requireThat(ids.size > 0 && links(index).filter(([, label]) => /^ADR-\d{3}$/.test(label)).length === ids.size,
  'ADR 索引数量不符')
if (errors.length) {
  console.error(errors.join('\n'))
  process.exitCode = 1
} else {
  console.log('校验通过，%d 份 ADR，%d 份手册，%d 份模板，%d 处本地引用。', ids.size, guides.length, templates.length, count)
}
