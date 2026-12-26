export type BoardDirectory = Record<string, string>
export interface SelectionScore {
  raw: number
  parts: Record<'trend' | 'relative' | 'activity' | 'liquidity' | 'protection', number>
  metrics: Record<'close' | 'ma20' | 'ma60' | 'previousMa20' | 'return20' | 'relative20'
    | 'risingShare' | 'medianYi' | 'drawdown' | 'deviation' | 'volumeRatio', number>
  reasons: string[]
  risks: string[]
  invalidation: string[]
  exclusions: string[]
}
export interface Candidate {
  code: string
  name: string
  rank: number
  score: SelectionScore
}
export interface SelectionReport {
  runId: string
  board: string
  name: string
  date: string
  strategy: string
  benchmark: number
  total: number
  excluded: number
  missing: number
  scored: number
  coverage: number
  gaps: Record<string, number>
  candidates: Candidate[]
  filtered: Candidate[]
}
export interface SelectionView {
  state: 'READY' | 'GENERATING' | 'BUSY' | 'UNAVAILABLE' | 'LOW_COVERAGE'
  targetDate: string | null
  // 新批次未发布时，published 可能仍是上一交易日的榜单。
  published: SelectionReport | null
  withheld: SelectionReport | null
  publishedAt: number | null
  tradingToday: boolean
  cutoffAt: number
}
export interface SelectionDetail {
  runId: string
  board: string
  date: string
  benchmark: number
  stock: Candidate
  candles: {
    date_ms: number
    open_price: number
    high_price: number
    low_price: number
    close_price: number
    volume: number | null
    turnover: number | null
  }[]
}
export interface FinancialFacts {
  disclosure: string
  revenue: number | null
  profit: number | null
  roe: number
  cashRatio: number | null
  debt: number
  notes: string[]
}
export interface FinancialRow {
  code: string
  name: string
  oldRank: number
  technical: number
  oldPick: boolean
  facts: FinancialFacts
  parts: Record<'revenue' | 'profit' | 'roe' | 'cash' | 'debt', number>
  total: number
  filtered: boolean
}
export type RankingMode = 'COMBINED' | 'FINANCIAL_SECTOR' | 'LOW_COVERAGE' | 'UNAVAILABLE'
export interface CombinedView {
  state: RankingMode | 'PENDING' | 'GENERATING' | 'BUSY' | 'STALE'
  runId: string
  period: string | null
  complete: number
  entries: { stock: Candidate; rank: number; finance: FinancialRow }[]
  medians: Record<string, number>
  publishedAt: number | null
}
export type SelectionRoutes = {
  boards: BoardDirectory
  [path: `boards/${string}`]: SelectionView | CombinedView
  [path: `runs/${string}/stocks/${string}`]: SelectionDetail
}
export type SelectionResult<P extends keyof SelectionRoutes> =
  P extends `boards/${string}/combined/${string}` ? CombinedView :
  P extends `boards/${string}` ? SelectionView : SelectionRoutes[P]
