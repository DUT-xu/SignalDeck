import type { listingBoard } from '../quotes'
import type { Channel, NewsItem, SectorPage } from './market'
export type Amount = number | null | undefined
export interface StockId { code: string; name: string; industry?: string }
type CandlePrice = number | '-'
export interface CandleRow<T extends CandlePrice = CandlePrice> {
  label: string
  candle: [open: T, close: T, low: T, high: T]
  volume: number | null
  partial?: boolean
  close?: number
}
export type SectorQuery = Pick<SectorPage,'tag'|'sort'|'order'|'page'|'size'>
export interface SectorItem extends StockId {
  price: number | null
  stale?: boolean
  previousClose?: Amount
  change: number | null
  turnover: number | null
  volume: number | null
  time?: Amount
  points?: string
}
export type SectorBoard = Partial<SectorQuery> & Pick<SectorPage,'tag'|'total'> & {
  items: SectorItem[]
  unavailableCount?: number
  stale?: boolean
  previousCloseOnly?: boolean
}

export interface ScreenStock extends StockId {
  price?: Amount
  change?: Amount
  open?: Amount
  high?: Amount
  low?: Amount
  prevPrice?: Amount
  time?: Amount
  delta?: Amount
  volume?: Amount
  turnover?: Amount
  stale?: boolean
  closes?: number[]
  board?: ReturnType<typeof listingBoard>
  points?: string
  trendDays?: number
}
export type NewsChannel = Channel | 'watch'
export type Headline = Pick<NewsItem,'id'|'title'|'time'> & Partial<NewsItem> & {
  related?: StockId[]
  official?: boolean
}

export interface AnalysisSettings {
  preview: boolean
  stocks: StockId[]
  dark: boolean
  addToWatchlist: (stock: StockId) => boolean | Promise<boolean>
  watchLocked: boolean
  watchFull: boolean
  watchError: string
}
