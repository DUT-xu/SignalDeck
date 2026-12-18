// 旧版自选列表只存过下列六位代码。只迁移已知标的，不猜测新代码的交易所。
export const instruments = [
  ['000001.SH', '上证指数'],
  ['399001.SZ', '深证成指'],
  ['399006.SZ', '创业板指'],
  ['600519.SH', '贵州茅台'],
  ['300750.SZ', '宁德时代'],
  ['600036.SH', '招商银行'],
  ['002594.SZ', '比亚迪'],
  ['601318.SH', '中国平安'],
  ['688981.SH', '中芯国际'],
  ['300059.SZ', '东方财富'],
  ['601899.SH', '紫金矿业'],
  ['600900.SH', '长江电力'],
].map(([code, name]) => ({ code, name }))

export const indices = instruments.slice(0, 3)
export const isIndex = (code) => indices.some((s) => s.code === code)
export function normalizeCodes(codes) {
  const full = codes.map(
    (code) =>
      instruments.find((s) => s.code.slice(0, 6) === code)?.code ?? code,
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
export const timestamp = (ms) =>
  Number.isFinite(ms) ? snapshotFormat.format(ms) : ''

export function barQuery(code, period, adjust, now = Date.now()) {
  const days = [0, 90, 420, 1790][period]
  return {
    code,
    interval: ['', '1d', '1w', '1mo'][period],
    from: dayFormat.format(now - days * 86400000),
    to: dayFormat.format(now),
    ...(!isIndex(code) && !code.endsWith('.TI') ? { adjust } : {}),
  }
}

export function candles(history, request) {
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
      ),
      volume: Number.isFinite(r.volume) ? r.volume : null,
      partial: r.partial === true,
    }))
}

export function points(prices) {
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

// 与指数概览口径一致，近 20 日只取已完成且有收盘价的交易日。
export function dailyTrend(rows) {
  return points(
    rows
      .filter((r) => !r.partial && Number.isFinite(r.candle[1]))
      .slice(-20)
      .map((r) => r.candle[1]),
  )
}
