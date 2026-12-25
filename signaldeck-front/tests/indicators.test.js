import test from 'node:test'
import assert from 'node:assert/strict'
import { bands, kdj, macd, rsi } from '../src/indicators.ts'
import { movingAverage } from '../src/market.ts'
import { amplitude, barQuery, followStats } from '../src/quotes.ts'

const rows = (size, val = i => i + 1) => Array.from({ length: size }, (_, i) => {
  const close = val(i)
  return { candle: [close, close, close, close] }
})
function near(actual, expected) {
  assert.ok(Number.isFinite(actual) && Math.abs(actual - expected) < 1e-8, String(actual))
}

test('MA60、布林带取完整窗口，收盘价缺失时不跨空档', () => {
  const bars = rows(120)
  const ma = movingAverage(bars, 60)
  assert.equal(ma[58], null)
  assert.equal(ma[60], 31.5)
  const { MID, UPPER, LOWER } = bands(bars)
  assert.equal(MID[18], null)
  assert.equal(MID[19], 10.5)
  near(UPPER[19], 10.5 + 2 * Math.sqrt(33.25))
  near(LOWER[19], 10.5 - 2 * Math.sqrt(33.25))
  bars[78].candle[1] = '-'
  assert.equal(bands(bars).MID[97], null)
  assert.equal(bands(bars).MID[98], 89.5)
})

test('MACD 在恒价序列的一次上跳后按 12、26、9 平滑，柱值乘二', () => {
  const bars = rows(41, i => i === 40 ? 11 : 10)
  const { DIF, DEA, MACD } = macd(bars)
  const expected = 2 / 13 - 2 / 27
  assert.equal(DIF[24], null)
  assert.equal(MACD[32], null)
  near(MACD[39], 0)
  near(DIF[40], expected)
  near(DEA[40], expected / 5)
  near(MACD[40], expected * 1.6)
})

test('KDJ 以 50 为初值，使用九期最高最低价，J 允许超过 100', () => {
  const { K, D, J } = kdj(rows(24))
  assert.equal(K[7], null)
  near(K[8], 200 / 3)
  near(D[8], 500 / 9)
  near(J[8], 800 / 9)
  assert.ok(J.some(v => v > 100))
  assert.equal(kdj(rows(12, () => 10)).J.at(-1), 50)
})

test('RSI 正确处理短序列、单边上涨下跌、横盘、断点和递推', () => {
  assert.equal(rsi(rows(6), 6).at(-1), null)
  near(rsi(rows(7), 6).at(-1), 100)
  near(rsi(rows(7, i => 7 - i), 6).at(-1), 0)
  near(rsi(rows(7, () => 1), 6).at(-1), 50)
  near(rsi(rows(4, i => [1, 3, 2, 3][i]), 2).at(-1), 80)
  const bars = rows(100)
  bars[98].candle[1] = '-'
  assert.equal(rsi(bars, 6).at(-1), null)
  assert.equal(macd(bars).MACD.at(-1), null)
  assert.equal(kdj(bars).K.at(-1), null)
})

test('关注表现按上海自然日与原始价格计算，缺失值不当零', () => {
  const data = { followTime: '2026-12-16T23:30:00', followPrice: 10 }
  const now = Date.parse('2026-12-16T16:00:00Z')
  assert.equal(followStats(data, 12, now).days, 1)
  near(followStats(data, 12, now).change, 20)
  assert.equal(followStats({ ...data, followPrice: null }, 12, now).change, null)
  assert.equal(followStats(data, null, now).change, null)
  near(amplitude({ high: 103, low: 98, prevPrice: 100 }), 5)
  assert.equal(amplitude({ high: 103, low: 98, prevPrice: 0 }), null)
  assert.equal(amplitude({ high: 103, low: null, prevPrice: 100 }), null)
})

test('个股预热窗口独立于板块、指数，保留复权类型', () => {
  for (const period of [1, 2, 3]) {
    const query = barQuery('600519.SH', period, 'backward')
    assert.equal(query.adjust, 'backward')
    assert.ok(query.from < barQuery('000001.SH', period).from)
    assert.equal(barQuery('881101.TI', period).from, barQuery('000001.SH', period).from)
  }
})
