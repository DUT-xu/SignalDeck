import test from 'node:test'
import assert from 'node:assert/strict'
import { loadWatchNews, matchWatchNews } from '../src/watchNews.ts'

const bank = { code: '600036.SH', name: '招商银行' }
const auto = { code: '002594.SZ', name: '比亚迪' }
const signal = new AbortController().signal
const item = (id, title, time = 1) => ({ id, title, time })
const page = (...items) => ({ items, nextCursor: null })

test('按最新名单重新匹配已加载页，合并跨来源文章并保留所有关联股', () => {
  const sources = {
    flash: page({ ...item('1', '招商银行'), detailId: 'a' }, item('2', '无关')),
    notices: page({ ...item('3', '公告', 3), summary: '比亚迪', detailId: 'a' }),
    moves: page(item('1', '600036  异动', 4)),
  }
  const rows = matchWatchNews(sources, [bank, auto], '')
  assert.deepEqual(rows.map(r => r.id), ['move:1', 'article:a'])
  assert.deepEqual(rows[1].related, [auto, bank])
  assert.equal(rows[1].official, false)
  assert.deepEqual(matchWatchNews(sources, [auto], '').map(r => r.related), [[auto]])
  assert.deepEqual(matchWatchNews(sources, [], ''), [])
})

test('区分同号指数、长数字和小数，支持除权标记、全角名称和缺名时的独立代码', () => {
  const stocks = [{ name: '000001.SZ', code: '000001.SZ' }, { ...bank, name: 'XD招商银行' }, {name:'TCL智家',code:'002668.SZ'}]
  const titles = ['上证 000001.SH', '10000010', '0.000001', '招商银行', '000001.sz', 'ＴＣＬ智家', '（000001）']
  const rows = matchWatchNews({ flash: page(...titles.map((title,i) => item(String(i), title))) }, stocks, '')
  assert.deepEqual(rows.map(row => row.title), titles.slice(3))
})

test('单股只向公告与异动传代码，正式公告即使无名称也关联，快讯仍须匹配', async () => {
  const queries = []
  const { sources } = await loadWatchNews({}, 'reset', auto.code, false, signal, async (_, params) => {
    queries.push(params)
    return page(item('1', '股东大会'))
  })
  assert.deepEqual(queries.map(q => q.code), [undefined, auto.code, auto.code])
  assert.ok(queries[2].date)
  const rows = matchWatchNews(sources, [bank, auto], auto.code)
  assert.deepEqual(rows.map(r => r.id), ['notice:1', 'move:1'])
  assert.equal(rows[0].official, true)
  assert.deepEqual(rows[0].related, [auto])
})

test('聚合只调用三个频道，增量保留独立的历史游标，重复游标终止，异动刷新替换', async () => {
  const cursor = '99999999999999999999'
  const calls = []
  let step = 0
  const request = async (_, query) => {
    calls.push(query)
    return { items: [{ ...item('a' + step, bank.name, step + 1), seq: 'seq' + step }],
      nextCursor: query.channel === 'moves' ? null : query.channel === 'flash' ? cursor : '10.3e3' }
  }
  let { sources } = await loadWatchNews({}, 'reset', '', false, signal, request)
  assert.equal(calls.length, 3)
  assert.ok(calls.every(q => !q.code))
  step++
  ;({ sources } = await loadWatchNews(sources, 'update', '', false, signal, request))
  assert.deepEqual(calls[3], {channel: 'flash', cursor: 'seq0', since: 1})
  assert.equal(sources.moves.items.length, 1)
  step++
  ;({ sources } = await loadWatchNews(sources, 'more', '', false, signal, request))
  assert.deepEqual(calls.slice(6).map(q => q.cursor), [cursor, '10.3e3'])
  assert.equal(sources.flash.items.length, 3)
  assert.ok(Object.values(sources).every(source => !source.cursor))
})

test('部分失败保留其他来源，失效和取消立即停止后续请求，预览不联网', async () => {
  const result = await loadWatchNews({}, 'reset', '', false, signal, async (_, q) => {
    if (q.channel === 'notices') throw Error('unavailable')
    return page(item('a', bank.name))
  })
  assert.ok(result.failed && result.succeeded && result.sources.flash && result.sources.moves)
  const expired = async () => { throw Error('expired') }
  await assert.rejects(loadWatchNews({}, 'reset', '', false, signal, expired), /expired/)
  const controller = new AbortController()
  await assert.rejects(loadWatchNews({}, 'reset', '', false, controller.signal, async () => {
    controller.abort()
    return page()
  }), {name:'AbortError'})
  const demo = await loadWatchNews({}, 'reset', '', true, signal, expired)
  assert.ok(matchWatchNews(demo.sources, [bank], '').length)
})

test('首屏快讯先展示，切换筛选后慢公告不得再发布旧结果', async () => {
  const controller = new AbortController()
  const snapshots = []
  const request = async (_, q) => {
    if (q.channel === 'notices') controller.abort()
    return page(item('a', bank.name))
  }
  await assert.rejects(loadWatchNews({}, 'reset', bank.code, false, controller.signal,
    request, sources => snapshots.push(Object.keys(sources))), { name: 'AbortError' })
  assert.deepEqual(snapshots, [['flash']])
})
