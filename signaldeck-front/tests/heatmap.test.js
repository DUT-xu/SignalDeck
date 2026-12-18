import test from 'node:test'
import assert from 'node:assert/strict'
import { byTurnover, heatLevel, layoutTiles } from '../src/heatmap.js'
import { matchesSectorQuery, previewSectors, sectorPage } from '../src/sectors.js'
import { barQuery, candles } from '../src/quotes.js'

test('面积只按有效成交额分配，零值、缺失和负数不占位', () => {
  const rows = [20, null, 0, -1, 50, 30, NaN].map((turnover) => ({ turnover }))
  const ranked = byTurnover(rows)
  assert.deepEqual(ranked.map(r => r.turnover), [50, 30, 20])
  assert.deepEqual(layoutTiles([], 10, 10), [])
  assert.deepEqual(layoutTiles(ranked, 0, 10), [])
  for (const [width, height] of [[1200, 450], [320, 520]]) {
    const tiles = layoutTiles(ranked, width, height)
    for (const { row, x, y, w, h } of tiles) {
      assert.ok(Math.abs(w * h / (width * height) - row.turnover / 100) < 1e-10)
      assert.ok(x >= 0 && y >= 0 && x + w <= width && y + h <= height)
    }
  }
})

test('全榜矩形不重叠且不丢失小板块，等额时按代码稳定排列', () => {
  const rows = Array.from({length: 390}, (_, i) => ({ code: String(881390-i), turnover: i % 31 + 1 }))
  const tiles = layoutTiles(byTurnover(rows), 1100, 780)
  assert.equal(tiles.length, 390)
  assert.ok(tiles[0].row.code < tiles[1].row.code)
  const area = tiles.reduce((sum, t) => sum + t.w * t.h, 0)
  assert.ok(Math.abs(area - 1100 * 780) < 1e-6)
  for (const [i, a] of tiles.entries()) {
    for (const b of tiles.slice(i + 1)) {
      assert.ok(a.x + a.w <= b.x + 1e-7 || b.x + b.w <= a.x + 1e-7 ||
        a.y + a.h <= b.y + 1e-7 || b.y + b.h <= a.y + 1e-7)
    }
  }
})

test('色阶按百分数处理，缺失与平盘使用中性色', () => {
  assert.deepEqual([-4, -1, -0.1, null, 0, undefined, 0.1, 1, 3].map(heatLevel),
    [-3, -2, -1, 0, 0, 0, 1, 2, 3])
})

test('列表与热力图响应不能串用，模拟榜单不截断', () => {
  const query = { tag: 'industry' }
  const list = { ...query, page: 1, size: 6, sort: 'turnover', order: 'desc' }
  assert.equal(previewSectors(query).items.length, 12)
  assert.equal(matchesSectorQuery(previewSectors(list), query), false)
  const map = sectorPage({ ...query, total: 1, items: [{ thscode: '881101.TI', turnover: 4000 }] }, query)
  assert.equal(matchesSectorQuery(map, list), false)
  assert.equal(map.items[0].code, '881101.TI')
})

test('板块三种周期均省略复权，拒绝其他板块的 K 线', () => {
  for (const period of [1, 2, 3]) {
    const params = barQuery('881101.TI', period, 'forward')
    assert.equal('adjust' in params, false)
    const data = { thscode: params.code, interval: params.interval, adjust: null, bars: [] }
    assert.deepEqual(candles(data, params), [])
    assert.throws(() => candles({ ...data, thscode: '886042.TI' }, params))
  }
})
