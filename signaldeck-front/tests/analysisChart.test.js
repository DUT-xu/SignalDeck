import test from 'node:test'
import assert from 'node:assert/strict'
import { chartGuide, chartRows } from '../src/analysisChart.js'

const candles = Array.from({ length: 80 }, (_, i) => ({
  date: new Date(Date.UTC(2025, 0, i + 1)).toISOString().slice(0, 10),
  open: 8, close: 10, low: 7, high: 11, volume: 50,
}))
const data = { 收: 10, 截至: candles.at(-1).date, 有效根数: 80, MA20: 9, 成交量相对前5期均量倍数: 0.88 }

test('图解保留预热历史和开收低高顺序，拒绝与指标不匹配的周期', () => {
  const rows = chartRows(candles, data)
  assert.equal(rows.length, 80)
  assert.deepEqual(rows[0].candle, [8, 10, 7, 11])
  assert.deepEqual(chartRows(undefined, data), [])
  for (const invalid of [{ 收: 11 }, { 截至: '2025-01-01' }, { 有效根数: 79 }]) {
    assert.deepEqual(chartRows(candles, { ...data, ...invalid }), [])
  }
})

test('读图说明与指标和周期对应，不把缺失值解释成零', () => {
  assert.match(chartGuide(data, 'MA', 'VOL'), /高于 MA20.*低 12%/)
  assert.match(chartGuide({ ...data, BOLL上轨: 9, BOLL下轨: 6 }, 'BOLL', 'VOL'), /高于上轨/)
  assert.match(chartGuide({ ...data, RSI14: 43 }, 'MA', 'RSI'), /低于中线/)
  assert.doesNotMatch(chartGuide({}, 'MA', 'VOL'), /NaN|undefined|量柱/)
})
