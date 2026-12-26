import type { History, Quote } from './types/market'
import type { WatchItem } from './types/account'
import type { CandleRow, Amount } from './types/ui'
export const indexGroups = [
  { name: '市场概览', items: [
    ['000001.SH', '上证指数'], ['399001.SZ', '深证成指'], ['399006.SZ', '创业板指'], ['899050.BJ', '北证50'],
  ] },
  { name: '规模指数', items: [
    ['000016.SH', '上证50'], ['000300.SH', '沪深300'], ['000905.SH', '中证500'], ['000852.SH', '中证1000'],
  ] },
  { name: '特色指数', items: [['000688.SH', '科创50'], ['399673.SZ', '创业板50']] },
].map(({ name, items }) => ({ name, items: items.map(([code, name]) => ({ code: code!, name: name! })) }))

export const indices = indexGroups.flatMap(group => group.items)
export const isIndex = (code: string) => indices.some(s => s.code === code)
const knownStocks = [
  ['600519.SH', '贵州茅台'],
  ['300750.SZ', '宁德时代'],
  ['600036.SH', '招商银行'],
  ['002594.SZ', '比亚迪'],
  ['601318.SH', '中国平安'],
  ['688981.SH', '中芯国际'],
  ['300059.SZ', '东方财富'],
  ['601899.SH', '紫金矿业'],
  ['600900.SH', '长江电力'],
].map(([code, name]) => ({ code: code!, name: name! }))

export const instruments = [...indices, ...knownStocks]
// 旧版六位代码只按当时的目录迁移，不能把 000300 等同号个股自动认作新增指数。
const legacyInstruments = [...indices.slice(0, 3), ...knownStocks]

// 仅用于自选股支持的 A 股。前缀与交易所要同时匹配，避免混淆同号指数和个股。
const listingBoards = [
  { pattern: /^60[0135]\d{3}\.SH$/, label: '沪', name: '沪市主板' },
  { pattern: /^00[0-3]\d{3}\.SZ$/, label: '深', name: '深市主板' },
  { pattern: /^30[01]\d{3}\.SZ$/, label: '创', name: '创业板' },
  { pattern: /^688\d{3}\.SH$/, label: '科', name: '科创板' },
  { pattern: /^\d{6}\.BJ$/, label: '北', name: '北交所' },
]

export function listingBoard(code?: string) {
  if (!code || isIndex(code)) return
  return listingBoards.find(board => board.pattern.test(code))
}

export function normalizeCodes(codes: string[]) {
  const full = codes.map(
    (code) =>
      legacyInstruments.find((s) => s.code.slice(0, 6) === code)?.code ?? code,
  )
  return [
    ...new Set(
      full.filter(
        (code) => typeof code === 'string' && /^\d{6}\.(SH|SZ|BJ)$/.test(code),
      ),
    ),
  ]
}

const dayFormat = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})
const snapshotFormat = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hour12: false,
})
export const timestamp = (ms: Amount) =>
  Number.isFinite(ms) ? snapshotFormat.format(ms!) : ''

export function barQuery(code: string, period: number, adjust?: NonNullable<History["adjust"]>, now = Date.now()) {
  // 个股需要额外历史来预热 MA60、MACD 等指标。指数与板块仍使用原来的查询范围。
  const index = isIndex(code) || code.endsWith('.TI')
  const days = (index ? [0, 90, 420, 1790] : [0, 300, 1260, 3600])[period]!
  return {
    code,
    interval: ['', '1d', '1w', '1mo'][period] as History['interval'],
    from: dayFormat.format(now - days * 86400000),
    to: dayFormat.format(now),
    ...(!index ? { adjust } : {}),
  }
}

export function amplitude({ high, low, prevPrice }: Partial<Pick<Quote,"high"|"low"|"prevPrice">>) {
  if (![high, low, prevPrice].every(Number.isFinite) || low! <= 0 || high! < low! || prevPrice! <= 0) return null
  return (high! - low!) / prevPrice! * 100
}

// 加入价和最新价都取未复权快照。自然日按上海日期相减，不受用户所在时区影响。
export function followStats(follow: WatchItem, current: Amount, now = Date.now()) {
  const date = follow.followTime?.slice(0, 10)
  const elapsed = (Date.parse(dayFormat.format(now)) - Date.parse(date!)) / 86400000
  const base = follow.followPrice
  return {
    date,
    days: Number.isFinite(elapsed) && elapsed >= 0 ? elapsed : null,
    change: Number.isFinite(base) && base! > 0 && Number.isFinite(current) && current! > 0
      ? (current! - base!) / base! * 100 : null,
  }
}

export function candles(history: History, request: ReturnType<typeof barQuery>): CandleRow[] {
  if (
    history.thscode !== request.code ||
    history.interval !== request.interval ||
    (history.adjust ?? undefined) !== request.adjust ||
    !Array.isArray(history.bars)
  )
    throw new Error('unexpected history')
  return history.bars
    .filter((r) => Number.isFinite(r.dateMs))
    .map((r) => ({
      label: dayFormat.format(r.dateMs),
      // ECharts 的顺序为开、收、低、高。数据缺失留空，不能绘制成零价。
      candle: [r.open, r.close, r.low, r.high].map((v) =>
        Number.isFinite(v) ? v : '-',
      ) as CandleRow['candle'],
      volume: Number.isFinite(r.volume) ? r.volume : null,
      partial: r.partial === true,
    }))
}

// 每条小图按自身价格区间缩放，纵向振幅不能跨标的比较。全程同价时绘制水平线。
export function points(prices: number[]) {
  const data = prices.filter(Number.isFinite)
  if (data.length < 2) return ''
  const low = Math.min(...data)
  const span = Math.max(...data) - low
  return data
    .map(
      (price, i) =>
        (120 * i) / (data.length - 1) +
        ',' +
        (span ? 47 - (44 * (price - low)) / span : 25),
    )
    .join(' ')
}

// 按已收盘且有价格的交易日计数，排除盘中尚未完成的日线。
export function dailyTrend(rows: CandleRow[], days = 20) {
  return points(
    rows
      .filter(r => !r.partial)
      .map(r => r.candle[1])
      .filter((close): close is number => Number.isFinite(close))
      .slice(-days),
  )
}
