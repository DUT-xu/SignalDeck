import test from 'node:test'
import assert from 'node:assert/strict'
import { curve, dateRange, historyRows, mean, pairedRows, pct } from '../src/validation.ts'

function batch(day, board, lastExit, gain) {
  return { day, board, lastExit, paired: true, totals: {
    v1: { count: 2, gain: gain * 2, drawdown: 6 },
    v2: { count: 1, gain: gain + 1, drawdown: 4 },
  } }
}

test('信号区间按北京时间跨年，首尾均计入', () => {
  assert.deepEqual(dateRange(2, new Date('2025-12-31T16:00:01Z')), { from: '2025-12-31', to: '2026-01-01' })
})

test('区分零收益和缺失样本', () => {
  assert.equal(pct(mean({ count: 0, gain: 0 }, 'gain')), '—')
  assert.equal(pct(mean({ count: 2, gain: 0 }, 'gain')), '0.00%')
  assert.equal(pct(1.25), '+1.25%')
})

const rows = [
  batch('2026-01-05', 'A', '2026-01-09', 4),
  batch('2026-01-05', 'B', '2026-01-12', 6),
  batch('2026-01-09', 'A', '2026-01-13', 7),
  batch('2026-01-12', 'A', '2026-01-16', -2),
  { ...batch('2026-01-12', 'B', null, 99), paired: false },
]

test('仅纳入配对批次，同日行业等权，回撤单独计算', () => {
  assert.deepEqual(curve(rows, 'gain').map(r => r.a), [5, 7, -2])
  assert.deepEqual(pairedRows(rows, 'board').map(r => r.count), [3, 1])
  assert.equal(curve(rows, 'drawdown')[0].a, 3)
})

test('复投等待同日最迟退出，跳过重叠信号，退出日缺失时停止展示', () => {
  const result = curve(rows, 'compound')
  assert.deepEqual(result.map(r => r.id), ['2026-01-12', '2026-01-16'])
  assert.equal(pct(result[1].a), '+2.90%')
  assert.equal(pct(result[1].b), '+4.94%')
  assert.deepEqual(curve([{ ...rows[0], lastExit: null }], 'compound'), [])
})

test('已结算覆盖同日同行业留档，保留其他待结算记录', () => {
  const pending = { day: '2026-01-06', board: 'A' }
  assert.deepEqual(historyRows({ tracked: [pending, { day: rows[0].day, board: 'A' }], batches: [rows[0]] }), [pending, rows[0]])
})
