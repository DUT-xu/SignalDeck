import { marketApi } from './api.ts'
import { mergeNews, newsDay, previewNews } from './news.ts'
import type { Headline, StockId } from './types/ui'

const channels = ['flash', 'notices', 'moves'] as const
type Source = typeof channels[number]
export type WatchSources = Partial<Record<Source, {
  items: Headline[]
  cursor: string
  truncated?: boolean
  day?: string
}>>

function samplePage(channel: Source, code: string) {
  const names = ['贵州茅台', '宁德时代', '招商银行', '比亚迪', '中国平安', '士兰微']
  const items = previewNews(channel).map((item, i) => ({
    ...item, title: (code && channel !== 'flash' ? '' : names[i] + ' · ') + item.title,
  }))
  return { items, nextCursor: '', truncated: false }
}

// 合并流不能共享游标。刷新只更新头部，保留已加载的历史页和各自的下一页位置。
export async function loadWatchNews(previous: WatchSources, mode: string, code: string,
  preview: boolean, signal: AbortSignal, request = marketApi, onPage?: (sources: WatchSources) => void) {
  const sources = { ...previous }
  const day = newsDay()
  if (sources.moves?.day !== day) delete sources.moves
  let failed = false
  let succeeded = false
  // 串行复用三份公共缓存，避免与专题侧栏争用全部上游并发名额。
  for (const channel of channels) {
    const old = sources[channel]
    const cursor = mode === 'more' ? old?.cursor : ''
    if (mode === 'more' && !cursor) continue
    const first = old?.items[0]
    const incremental = mode === 'update' && channel === 'flash' && first?.seq && first.time
      ? { cursor: first.seq, since: first.time } : {}
    const params = {
      channel,
      ...(code && channel !== 'flash' ? { code } : {}),
      ...(channel === 'moves' ? { date: day } : {}),
      ...(cursor ? { cursor } : {}),
      ...incremental,
    }
    signal.throwIfAborted()
    try {
      const data = preview ? samplePage(channel, code) : await request('news', params, signal)
      signal.throwIfAborted()
      const keep = mode !== 'reset' && channel !== 'moves' && old
      sources[channel] = {
        items: mergeNews(keep ? old.items : [], data.items, channel),
        cursor: keep && mode === 'update' && old.items.length ? old.cursor
          : data.nextCursor && data.nextCursor !== cursor ? data.nextCursor : '',
        truncated: data.truncated, day,
      }
      succeeded = true
    } catch (e) {
      if (signal.aborted || (e as Error).message === 'expired') throw e
      failed = true
      continue
    }
    // 首屏有匹配就先显示，较慢的公告或异动不会阻塞阅读。历史翻页完成后统一排序。
    if (mode === 'reset' && channel !== 'moves') onPage?.({ ...sources })
  }
  return { sources, failed, succeeded }
}

function normalize(text: string) {
  return text.normalize('NFKC').toUpperCase()
}

// 只匹配标题与摘要中的独立证券代码，避免把金额小数、长编号或其他交易所的同号指数当作个股。
function tickers(text: string) {
  const matches = text.matchAll(/(?<![\d.])(\d{6})(?:\.(SH|SZ|BJ))?(?!\d|\.[A-Z\d])/g)
  return new Set(Array.from(matches, m => m[0]))
}

export function matchWatchNews(sources: WatchSources, stocks: StockId[], code: string) {
  const members = stocks.filter(s => !code || s.code === code).map(stock => {
    const name = normalize(stock.name).trim().replace(/^(XD|XR|DR)(?=[\u4e00-\u9fff])/, '')
    return { stock, ticker: stock.code.slice(0, 6), name: name === stock.code || /^\d+$/.test(name) ? '' : name }
  })
  const rows = new Map<string, Headline>()
  for (const channel of channels) {
    const scoped = !!code && channel !== 'flash'
    const official = scoped && channel === 'notices'
    for (const item of sources[channel]?.items ?? []) {
      const text = normalize(item.title + ' ' + (item.summary || ''))
      const codes = tickers(text)
      const related = members.filter(({ stock, ticker, name }) =>
        scoped || codes.has(stock.code) || codes.has(ticker) || (name && text.includes(name))
      ).map(m => m.stock)
      if (!related.length) continue
      // 公告快讯可能与普通快讯是同一篇文章。正式公告和异动各有独立 ID 空间。
      const kind = official ? 'notice' : channel === 'moves' ? 'move' : 'article'
      const id = kind + ':' + (item.detailId || item.id)
      const existing = rows.get(id)
      for (const stock of existing?.related ?? []) {
        if (!related.includes(stock)) related.push(stock)
      }
      const label = channel === 'notices' ? (official ? '公告' : '公告快讯')
        : channel === 'moves' ? '异动' : item.label || '快讯'
      rows.set(id, { ...item, id, label, related, official })
    }
  }
  return mergeNews([], [...rows.values()], 'flash')
}
