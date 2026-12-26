import type { Amount, CandleRow } from './types/ui'
// 仅用于访客预览，登录后的报价和历史数据都从 /api/market 获取。
export const stocks = ([
  ['上证指数', '000001', 3382.18, 0.68],
  ['深证成指', '399001', 10584.32, -0.42],
  ['创业板指', '399006', 2186.65, 1.12],
  ['北证50', '899050', 815.33, -1.35],
  ['上证50', '000016', 2750.72, 0.42],
  ['沪深300', '000300', 4036.52, 0.71],
  ['中证500', '000905', 5869.41, -0.53],
  ['中证1000', '000852', 6238.90, 0.38],
  ['科创50', '000688', 1042.35, 1.27],
  ['创业板50', '399673', 1982.36, -0.89],
  ['贵州茅台', '600519', 1742.5, 0.86, '白酒'],
  ['宁德时代', '300750', 184.2, -1.35, '电池'],
  ['招商银行', '600036', 35.88, 0.56, '银行'],
  ['比亚迪', '002594', 252.3, 2.04, '汽车整车'],
  ['中国平安', '601318', 48.76, -0.73, '保险'],
  ['中芯国际', '688981', 91.22, 1.35, '半导体'],
  ['东方财富', '300059', 23.68, -0.85, '证券'],
  ['紫金矿业', '601899', 26.52, 1.52, '工业金属'],
  ['长江电力', '600900', 25.82, -0.23, '电力'],
] as [string,string,number,number,string?][]).map(([name, code, price, change, industry = '指数']) => ({ name, code, price, change, industry }))
export const price = (n: Amount | string) =>
  Number.isFinite(n)
    ? (n as number).toLocaleString('en-US', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      })
    : '—'
export const pct = (s: {change?: Amount}) =>
  Number.isFinite(s.change)
    ? (s.change! > 0 ? '+' : '') + s.change!.toFixed(2) + '%'
    : '—'
export const color = (s: {change?: Amount}) =>
  s.change! > 0 ? 'up' : s.change! < 0 ? 'down' : 'flat'

export const candleColors = { up: '#ed303b', down: '#069454', flat: '#98a2b3' }

// 量柱跟随本周期的开收价，不能用相对昨收的涨跌幅判断。
export function volumeColor([open, close]: CandleRow["candle"], colors = candleColors) {
  if (!Number.isFinite(open) || !Number.isFinite(close) || open === close)
    return colors.flat
  return close > open ? colors.up : colors.down
}

// 均线分别按当前日、周或月 K 线的收盘价计算，不跨过缺失值拼接周期。
export function movingAverage(rows: CandleRow[], size: number) {
  return rows.map((_, i) => {
    if (i + 1 < size) return null
    let sum = 0
    for (let j = i + 1 - size; j <= i; j++) {
      const close = rows[j]!.candle[1]
      if (close === '-' || !Number.isFinite(close)) return null
      sum += close
    }
    return sum / size
  })
}

const compactFormat = new Intl.NumberFormat('zh-CN', {
  notation: 'compact',
  maximumFractionDigits: 2,
})
export const formatVolume = (shares: Amount) =>
  Number.isFinite(shares) ? compactFormat.format(shares!) + '股' : '—'
export const formatTurnover = (yuan: Amount) =>
  Number.isFinite(yuan) ? compactFormat.format(yuan!) + '元' : '—'

const pad = (n: number) => String(n).padStart(2, '0')

// Generate reproducible demo series, ending at the quoted price.
export function series(s: { code: string; price: number; change: number }, period = 0, count = period ? 60 : 241): CandleRow<number>[] {
  let seed = Number(s.code) + period * 50
  const rand = () => (seed = (seed * 16807) % 2147483647) / 2147483647
  let walk = 0
  const path = Array.from({ length: count }, () => (walk += rand() - 0.5))
  const scale = period ? 0.018 : 0.0016
  let previous = s.price / (1 + s.change / 100)
  const date = new Date(2026, 11, 16)
  const dates: string[] = []
  for (let i = 0; i < count; i++) {
    dates.unshift(
      period === 3
        ? date.getFullYear() + '-' + pad(date.getMonth() + 1)
        : pad(date.getMonth() + 1) + '/' + pad(date.getDate()),
    )
    if (period === 3) date.setMonth(date.getMonth() - 1)
    else
      do date.setDate(date.getDate() - (period === 2 ? 7 : 1))
      while (date.getDay() % 6 === 0)
  }
  return path.map((x, i) => {
    const t = i / (count - 1)
    const close =
      s.price *
      (1 +
        (x - path.at(-1)! * t) * scale -
        (((1 - t) * s.change) / 100) * (period ? 5 : 1.6))
    const open = i ? previous : close
    previous = close
    const time = 570 + i + (i > 120 ? 90 : 0)
    return {
      label: period
        ? dates[i]!
        : pad(Math.floor(time / 60)) + ':' + pad(time % 60),
      close: +close.toFixed(2),
      volume: Math.round((0.2 + rand()) * (1 + Math.pow(2 * t - 1, 6)) * 15000),
      candle: [
        open,
        close,
        Math.min(open, close) - (rand() * s.price * scale) / 2,
        Math.max(open, close) + (rand() * s.price * scale) / 2,
      ].map((v) => +v.toFixed(2)) as CandleRow<number>["candle"],
    }
  })
}
