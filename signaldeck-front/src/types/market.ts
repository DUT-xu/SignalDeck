// MarketViews 时间戳为毫秒，涨跌幅为百分数。缺失行情不能按 0 处理。
type Value = number | null
type Interval = '1d' | '1w' | '1mo'
type Adjustment = 'none' | 'forward' | 'backward'
type SectorTag = 'industry' | 'cn_concept'
export type Channel = 'flash' | 'notices' | 'moves' | 'topics'

export interface Instrument {
  thscode: string
  ticker: string
  name: string
  exchange: string
  assetType: string
}
export interface Valuation {
  thscode: string
  peTtm: Value
  pbMrq: Value
  timestamp: Value
}
interface Snapshot {
  thscode: string
  name: string
  lastPrice: Value
  changePct: Value
  volume: Value
  turnover: Value
  snapshotTime: Value
  recentCloses: { dateMs: number; close: number }[]
}
export interface Quote extends Snapshot {
  assetType: string
  change: Value
  prevPrice: Value
  open: Value
  high: Value
  low: Value
  stale: boolean
}
export interface Quotes {
  items: Quote[]
  unavailableCodes: string[]
}
export interface Constituent {
  thscode: string
  name: string
  lastPrice: number
  changePct: number
  turnover: Value
  snapshotTime: number
}
export interface IndexBoard {
  code: string
  total: number
  up: number
  flat: number
  down: number
  snapshotTime: number
  stale: boolean
  active: Constituent[]
  gainers: Constituent[]
  losers: Constituent[]
}
export interface Sector extends Snapshot {
  previousClose: Value
}
export interface SectorMap {
  tag: SectorTag
  total: number
  unavailableCount: number
  stale: boolean
  previousCloseOnly: boolean
  items: Sector[]
}
export interface SectorPage extends SectorMap {
  sort: 'changePct' | 'turnover'
  order: 'asc' | 'desc'
  page: number
  size: number
}
export interface Bar {
  dateMs: number
  open: number
  high: number
  low: number
  close: number
  volume: Value
  turnover: Value
  partial: boolean
}
export interface History {
  thscode: string
  interval: Interval
  adjust: Adjustment | null
  bars: Bar[]
  stale: boolean
}
export interface NewsItem {
  id: string
  title: string
  summary: string | null
  time: Value
  url: string | null
  seq: string | null
  detailId: string | null
  label: string | null
  important: boolean
  cover: string | null
}
export interface NewsPage {
  items: NewsItem[]
  nextCursor: string | null
  truncated: boolean
}
export interface NewsDetail {
  title: string
  source: string | null
  content: string
}

// marketApi 仅请求 JSON，封面图片直接交给浏览器加载。
type Query<P, R> = { params: P; result: R }
type Empty = Record<string, never>
export interface MarketEndpoints {
  overview: Query<Empty, Quotes>
  constituents: Query<{ code: string }, IndexBoard>
  'trading-day': Query<Empty, boolean>
  quotes: Query<{ codes: string }, Quotes>
  industries: Query<{ codes: string }, Record<string, string[]>>
  search: Query<{ q: string; limit?: number }, Instrument[]>
  valuation: Query<{ code: string }, Valuation>
  bars: Query<{ code: string; interval?: Interval; adjust?: Adjustment; from?: string; to?: string }, History>
  sectors: Query<Partial<Pick<SectorPage, 'tag' | 'sort' | 'order' | 'page' | 'size'>>, SectorPage>
  'sectors/heatmap': Query<{ tag?: SectorTag }, SectorMap>
  'sectors/detail': Query<{ tag?: SectorTag; code: string }, Quote>
  news: Query<{ channel?: Channel; cursor?: string; since?: string | number; date?: string; code?: string }, NewsPage>
  'news/detail': Query<{ kind?: 'notice' | 'article'; id: string }, NewsDetail>
}
// 前端超过 20 只时自行合并批次，仅保留 items。
export type MarketResult<K extends keyof MarketEndpoints> = K extends 'quotes'
  ? Pick<Quotes, 'items'> & Partial<Pick<Quotes, 'unavailableCodes'>> : MarketEndpoints[K]['result']
