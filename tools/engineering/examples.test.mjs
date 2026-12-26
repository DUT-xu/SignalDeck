import test from 'node:test'
import assert from 'node:assert/strict'
import { volumeColor, movingAverage } from '../../signaldeck-front/src/market.ts'
import { byTurnover } from '../../signaldeck-front/src/heatmap.ts'
import { mergeNews } from '../../signaldeck-front/src/news.ts'
import { financialSummary } from '../../signaldeck-front/src/financialSummary.ts'
import { selectionTiming } from '../../signaldeck-front/src/selectionTiming.ts'
import { readAnalysis } from '../../signaldeck-front/src/analysisStream.ts'
import samples from '../../docs/engineering/fixtures/examples.json' with { type: 'json' }

test('MKT-03 量柱按当期开收比较，平盘和缺失为中性色', () => {
  for (const { candle, color } of samples.candles)
    assert.equal(volumeColor(candle, { up: 'up', down: 'down', flat: 'flat' }), color)
})

test('MKT-03 均线窗口不跨缺口', () => {
  const { close, size, expected } = samples.average
  const rows = close.map(value => ({ candle: Array(4).fill(value) }))
  assert.deepEqual(movingAverage(rows, size), expected)
})

test('MKT-04 热力图过滤无成交额板块，同额按代码排列', () => {
  const { input, expected } = samples.heatmap
  assert.deepEqual(byTurnover(input).map(row => row.code), expected)
})

test('NEWS-02 跨页更正覆盖原消息，保留大序号字符串', () => {
  const { current, incoming, expected } = samples.news
  const merged = mergeNews(current, incoming, 'flash')
  assert.deepEqual(merged.map(row => [row.title, row.seq]), expected)
})

test('FIN-02 降幅小于行业仍应提示下降，缺失不当作零', () => {
  const { facts, medians, expected } = samples.finance
  assert.deepEqual(financialSummary(facts, medians), expected)
})

test('SEL-01 上一交易日的榜单在当日检查时刻切换状态', () => {
  const { cutoff, published, expected } = samples.selection
  const cutoffAt = Date.parse(cutoff)
  const view = { state: 'READY', tradingToday: true, cutoffAt, published: { date: published } }
  assert.deepEqual([cutoffAt - 1, cutoffAt].map(now => selectionTiming(view, null, now).label), expected)
})

function byteStream(body) {
  const stream = new ReadableStream({
    start(controller) {
      for (const byte of new TextEncoder().encode(body)) controller.enqueue(Uint8Array.of(byte))
      controller.close()
    },
  })
  return new Response(stream, { headers: { 'content-type': 'text/event-stream' } })
}

test('AI-03 逐字节拆分中文事件后仍可完整还原', async () => {
  const { partial, end, expected } = samples.stream
  const received = []
  await readAnalysis(byteStream(partial + end), (...args) => received.push(args))
  assert.deepEqual(received, expected)
})

test('AI-03 网络结束时缺少终止事件，报告未完成', async () => {
  await assert.rejects(readAnalysis(byteStream(samples.stream.partial), () => {}), /incomplete/)
})
