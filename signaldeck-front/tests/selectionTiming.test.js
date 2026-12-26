import test from 'node:test'
import assert from 'node:assert/strict'
import { selectionTiming } from '../src/selectionTiming.ts'

const cutoff = Date.parse('2026-12-21T15:15:00+08:00')
const view = { state: 'READY', published: { date: '2026-12-18' }, tradingToday: true,
  cutoffAt: cutoff, publishedAt: Date.parse('2026-12-18T08:10:00Z') }

test('区分两榜生成时间和行情日期，使用北京时间', () => {
  const current = selectionTiming(view, null, cutoff - 1)
  assert.equal(current.updated, '2026-12-18 16:10')
  assert.equal(current.next, '今日 15:15 后可刷新')
  assert.equal(selectionTiming(view, { publishedAt: view.publishedAt + 60000 }, cutoff - 1).updated, '2026-12-18 16:11')
})

test('收盘后、跨日及休市时避免错误提示', () => {
  assert.equal(selectionTiming(view, null, cutoff).label, '待检查')
  assert.equal(selectionTiming(view, null, cutoff + 86400000).label, '待检查')
  assert.match(selectionTiming({ ...view, tradingToday: false }, null, cutoff - 1).next, /下一交易日/)
  assert.match(selectionTiming({ ...view, published: { date: '2026-12-21' } }, null, cutoff).next, /下一交易日/)
})

test('失败和生成中不把历史榜单标为已更新', () => {
  assert.equal(selectionTiming(view, null, cutoff, false, '失败').label, '刷新失败')
  assert.equal(selectionTiming({ ...view, state: 'GENERATING' }, null, cutoff, true).label, '榜单生成中')
  assert.equal(selectionTiming({ ...view, state: 'LOW_COVERAGE' }, null, cutoff).label, '覆盖不足')
})
