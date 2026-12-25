import test from 'node:test'
import assert from 'node:assert/strict'
import { marketApi } from '../src/api.ts'
import { indexGroups, indices, isIndex, normalizeCodes, listingBoard, barQuery, candles, dailyTrend, points } from '../src/quotes.ts'
import { stocks, price, pct, formatVolume, movingAverage, volumeColor } from '../src/market.ts'

test('三组指数与预览目录一致，指数不使用个股板块和复权参数', () => {
  assert.deepEqual(indexGroups.map(group => group.items.length), [4, 4, 2])
  assert.equal(new Set(indices.map(item => item.code)).size, 10)
  assert.deepEqual(stocks.filter(item => item.industry === '指数').map(item => [item.code, item.name]),
    indices.map(item => [item.code.slice(0, 6), item.name]))
  for (const { code } of indices) {
    assert.equal(isIndex(code), true)
    assert.equal(listingBoard(code), undefined)
    assert.equal(barQuery(code, 1, 'forward').adjust, undefined)
  }
  assert.equal(isIndex('000016.SZ'), false)
  assert.equal(listingBoard('920001.BJ').name, '北交所')
  assert.deepEqual(normalizeCodes(['000016', '000016.SZ', '000016.SH']), ['000016.SZ', '000016.SH'])
})

test('MA5、MA10 以收盘价为准，周期不足或缺失时留空', () => {
  const rows = Array.from({ length: 12 }, (_, i) => ({ candle: [99, i + 1, 0, 100] }))
  assert.deepEqual(movingAverage(rows, 5).slice(0, 6), [null, null, null, null, 3, 4])
  assert.deepEqual(movingAverage(rows, 10).slice(8), [null, 5.5, 6.5, 7.5])
  rows[6].candle[1] = '-'
  assert.deepEqual(movingAverage(rows, 5).slice(6), [null, null, null, null, null, 10])
})

test('指数概览取近 30 个完整交易日，其他小图默认 20 日，单点不连线', () => {
  const prices = Array.from({ length: 36 }, (_, i) => i + 1)
  const rows = prices.map((close) => ({ candle: [1, close, 0, 100] }))
  rows.push({ candle: [1, '-', 0, 100] }, { candle: [1, 99, 0, 100], partial: true })
  assert.equal(dailyTrend(rows), points(prices.slice(-20)))
  assert.equal(dailyTrend(rows, 30), points(prices.slice(-30)))
  assert.equal(dailyTrend(rows.slice(0, 8), 30), points(prices.slice(0, 8)))
  assert.equal(dailyTrend(rows.slice(-3)), '')
})

test('量柱按本周期开收价红涨绿跌，开收相同或价格缺失时用灰色', () => {
  assert.equal(volumeColor([3839.25, 3842.19, 3833.09, 3851.22]), '#ed303b')
  assert.equal(volumeColor([12, 10, 9, 13]), '#069454')
  assert.equal(volumeColor([10, 10, 9, 11]), '#98a2b3')
  assert.equal(volumeColor(['-', 10, 9, 11]), '#98a2b3')
  assert.equal(volumeColor([10, '-', 9, 11]), '#98a2b3')
})

test('成交量按数量级显示股、万股、亿股，缺失值与零分开显示', () => {
  assert.equal(formatVolume(null), '—')
  assert.equal(formatVolume(0), '0股')
  assert.equal(formatVolume(9999), '9999股')
  assert.equal(formatVolume(10_000), '1万股')
  assert.equal(formatVolume(1_234_567), '123.46万股')
  assert.equal(formatVolume(100_000_000), '1亿股')
  assert.equal(formatVolume(53_809_241_000), '538.09亿股')
})

test('自选股上市板块按完整代码识别，指数、错配市场和未知代码不打标', () => {
  for (const [codes, label, name] of [
    [['600519.SH', '601318.SH', '603000.SH', '605001.SH'], '沪', '沪市主板'],
    [['000001.SZ', '001001.SZ', '002594.SZ', '003001.SZ'], '深', '深市主板'],
    [['300750.SZ', '301001.SZ'], '创', '创业板'],
    [['688981.SH'], '科', '科创板'],
    [['920001.BJ'], '北', '北交所'],
  ]) {
    for (const code of codes) {
      assert.equal(listingBoard(code)?.label, label)
      assert.equal(listingBoard(code)?.name, name)
    }
  }
  for (const code of ['000001.SH', '399001.SZ', '399006.SZ', '688981.SZ', '300750.SH', '300750', '510300.SH', undefined])
    assert.equal(listingBoard(code), undefined)
})

test('旧版标的仅按原有映射迁移，同号个股和指数不相互覆盖', () => {
  assert.deepEqual(
    normalizeCodes(['000001', '000001.SZ', '600519', '600519.SH', '123456']),
    ['000001.SH', '000001.SZ', '600519.SH'],
  )
})

test('K 线使用上海日期，指数省略复权参数，月线查询范围在五年内', () => {
  const now = Date.parse('2026-12-16T16:01:00Z')
  const index = barQuery('000001.SH', 3, 'forward', now)
  assert.equal(index.to, '2026-12-17')
  assert.ok(index.from > '2021-12-17')
  assert.equal(index.interval, '1mo')
  assert.ok(!('adjust' in index))
  assert.equal(barQuery('000001.SZ', 2, 'none', now).adjust, 'none')
})

test('K 线按 ECharts 格式显示，不把缺失成交量转成 0', () => {
  const request = barQuery('000001.SZ', 1, 'forward')
  const history = {
    thscode: request.code,
    interval: '1d',
    adjust: 'forward',
    bars: [
      {
        dateMs: Date.parse('2026-12-16T16:00:00Z'),
        open: 3,
        high: 5,
        low: 2,
        close: 4,
        volume: null,
        partial: true,
      },
    ],
  }
  assert.deepEqual(candles(history, request), [
    { label: '2026-12-17', candle: [3, 4, 2, 5], volume: null, partial: true },
  ])
  assert.throws(() => candles(history, { ...request, code: '600519.SH' }))
})

test('百分比原样显示，空值和横盘走势都有明确显示', () => {
  assert.equal(pct({ change: 1.74 }), '+1.74%')
  assert.equal(price(null), '—')
  assert.equal(pct({ change: null }), '—')
  assert.equal(points([0, 0]), '0,25 120,25')
  assert.equal(points([]), '')
})

test('21 个标的分为两批，均通过本站 Session 请求', async (t) => {
  const codes = Array.from({ length: 21 }, (_, i) => 600000 + i + '.SH')
  const batches = []
  t.mock.method(globalThis, 'fetch', async (url, opts) => {
    assert.equal(opts.credentials, 'include')
    assert.ok(url.startsWith('/api/market/quotes?'))
    const items = new URL(url, 'http://localhost').searchParams
      .get('codes')
      .split(',')
    batches.push(items.length)
    return Response.json({ code: 0, data: { items } })
  })
  const result = await marketApi(
    'quotes',
    { codes: codes.join(',') },
    new AbortController().signal,
  )
  assert.deepEqual(result.items, codes)
  assert.deepEqual(batches, [20, 1])
})

test('100 个自选的行业和额外查看一只股票的行情均按 20 个一批合并', async (t) => {
  const codes = Array.from({ length: 101 }, (_, i) => 600000 + i + '.SH')
  const batches = { quotes: [], industries: [] }
  t.mock.method(globalThis, 'fetch', async (url) => {
    const { pathname, searchParams } = new URL(url, 'http://localhost')
    const path = pathname.split('/').pop()
    const items = searchParams.get('codes').split(',')
    batches[path].push(items.length)
    const data = path === 'quotes' ? { items } : Object.fromEntries(items.map(code => [code, [code]]))
    return Response.json({ code: 0, data })
  })
  const { signal } = new AbortController()
  const quotes = await marketApi('quotes', { codes: codes.join(',') }, signal)
  const industries = await marketApi('industries', { codes: codes.slice(0, 100).join(',') }, signal)
  assert.deepEqual(quotes.items, codes)
  assert.deepEqual(Object.keys(industries), codes.slice(0, 100))
  assert.deepEqual(batches.quotes, [20, 20, 20, 20, 20, 1])
  assert.deepEqual(batches.industries, [20, 20, 20, 20, 20])
})

test('离开自选页后取消尚未发送的行业查询', async (t) => {
  const controller = new AbortController()
  const fetch = t.mock.method(globalThis, 'fetch', async () => {
    controller.abort()
    return Response.json({ code: 0, data: {} })
  })
  const codes = Array.from({ length: 100 }, (_, i) => 600000 + i + '.SH').join(',')
  await assert.rejects(marketApi('industries', { codes }, controller.signal), { name: 'AbortError' })
  assert.equal(fetch.mock.callCount(), 1)
})

test('过期登录与上游错误分别处理，不向页面传递上游信息', async (t) => {
  let code = 40100
  t.mock.method(globalThis, 'fetch', async () =>
    Response.json({ code, message: 'upstream detail' }),
  )
  const load = () => marketApi('overview', {}, new AbortController().signal)
  await assert.rejects(load(), { message: 'expired' })
  code = 50001
  await assert.rejects(load(), { message: 'unavailable' })
})
