import test from 'node:test'
import assert from 'node:assert/strict'
import { marketApi } from '../src/api.js'
import { formatTurnover, formatVolume, pct } from '../src/market.js'
import { previewSectors, sectorPage } from '../src/sectors.js'

const query = { tag: 'cn_concept', sort: 'turnover', order: 'asc', page: 2, size: 6 }

test('板块请求携带会话，使用服务端排序和分页结果', async (t) => {
  const data = {
    ...query, total: 390, unavailableCount: 3, stale: true,
    items: [{
      thscode: '886042.TI', name: '白酒概念', lastPrice: 2312.5,
      changePct: -1.25, turnover: 12345000000, volume: 6100000,
      snapshotTime: 123456789, recentCloses: [{ close: 20 }, { close: 19 }],
    }],
  }
  t.mock.method(globalThis, 'fetch', async (url, opts) => {
    assert.equal(url, '/api/market/sectors?tag=cn_concept&sort=turnover&order=asc&page=2&size=6')
    assert.equal(opts.credentials, 'include')
    return Response.json({ code: 0, data })
  })
  const result = sectorPage(await marketApi('sectors', query, new AbortController().signal), query)
  assert.equal(result.total, 390)
  assert.equal(result.unavailableCount, 3)
  assert.equal(result.stale, true)
  const row = result.items[0]
  assert.equal(row.code, '886042.TI')
  assert.equal(row.time, 123456789)
  assert.equal(pct(row), '-1.25%')
  assert.equal(formatTurnover(row.turnover), '123.45亿元')
  assert.equal(formatVolume(row.volume), '610万股')
  assert.equal(row.points, '0,3 120,47')
  assert.throws(() => sectorPage(data, { ...query, page: 1 }))
})

test('板块走势缺失不补模拟数据，成交额缺失和零分开显示', () => {
  const data = { ...query, total: 7, items: [{ thscode: '881001.TI', lastPrice: 2500 }] }
  const [row] = sectorPage(data, query).items
  assert.equal(row.price, 2500)
  assert.equal(row.points, '')
  assert.equal(pct(row), '—')
  assert.equal(formatTurnover(row.turnover), '—')
  assert.equal(formatTurnover(0), '0元')
})

test('盘前昨收独立展示，最新点位和涨跌幅不使用昨收替代', () => {
  const data = {
    ...query, total: 8, previousCloseOnly: true,
    items: [{ thscode: '881101.TI', lastPrice: null, previousClose: 3802.37 }],
  }
  const page = sectorPage(data, query)
  assert.equal(page.previousCloseOnly, true)
  assert.equal(page.items[0].previousClose, 3802.37)
  assert.equal(page.items[0].price, null)
  assert.equal(pct(page.items[0]), '—')
})

test('访客预览先按整个分类排序再分页，两个分类分别展示', () => {
  const first = previewSectors({ ...query, page: 1 })
  const second = previewSectors(query)
  assert.equal(first.items.length, 6)
  assert.equal(second.items.length, 6)
  assert.ok(first.items.at(-1).turnover < second.items[0].turnover)
  assert.ok(first.items.every((row) => row.points.split(' ').length === 20))
  const industry = previewSectors({ ...query, tag: 'industry', sort: 'changePct', order: 'desc', page: 1 })
  assert.equal(industry.items[0].name, '半导体')
  assert.equal(industry.items[0].change, 3.72)
})
