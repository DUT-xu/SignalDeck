import type { DayStats, ValidationSummary, Totals } from './types/validation'
export const strategies = ['技术榜', '综合榜']
export const bands = ['below5', '5-6', '6-7', '7-8', '8-9', '9-10']

export function dateRange(days: number, now = new Date()) {
  const to = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(now)
  const from = new Date(to)
  from.setUTCDate(from.getUTCDate() - days + 1)
  return { from: from.toISOString().slice(0, 10), to }
}

export function pct(n: number | null | undefined, signed = true) {
  if (!Number.isFinite(n)) return '—'
  const rounded = Number(n!.toFixed(2))
  return (signed && rounded > 0 ? '+' : '') + rounded.toFixed(2) + '%'
}

export function mean(total: Totals | undefined, key: keyof Totals) {
  return total?.count && Number.isFinite(total[key]) ? total[key] / total.count : null
}

// 每个行业信号日权重相同。先按日归并两榜共同可比的行业，再计算曲线。
export function pairedRows(batches: DayStats[], by: "day" | "board", key: "gain" | "drawdown" = 'gain') {
  const buckets = new Map<string, {id:string; count:number; a:number; b:number; exit:string; unknown:boolean}>()
  for (const batch of batches) {
    if (!batch.paired) continue
    const a = mean(batch.totals.v1, key)
    const b = mean(batch.totals.v2, key)
    if (a == null || b == null) continue
    const id = batch[by]
    const bucket = buckets.get(id) || { id, count: 0, a: 0, b: 0, exit: '', unknown: false }
    bucket.count++
    bucket.a += a
    bucket.b += b
    if (!batch.lastExit || batch.lastExit <= batch.day) bucket.unknown = true
    else if (batch.lastExit > bucket.exit) bucket.exit = batch.lastExit
    buckets.set(id, bucket)
  }
  return [...buckets.values()].map(row => ({
    ...row, a: row.a / row.count, b: row.b / row.count, diff: (row.b - row.a) / row.count,
  })).sort((x, y) => x.id.localeCompare(y.id))
}

export function curve(batches: DayStats[], mode: string) {
  const days = pairedRows(batches, 'day', mode === 'drawdown' ? 'drawdown' : 'gain')
  if (mode !== 'compound') return days
  // 信号收盘后才能确认，下一交易日开盘模拟入场。两榜同步换仓，不重复投入持有中的本金。
  if (days.some(d => d.unknown)) return []
  let exit = '', a = 1, b = 1
  const result = []
  for (const day of days) {
    if (day.id < exit) continue
    exit = day.exit
    a *= 1 + day.a / 100
    b *= 1 + day.b / 100
    result.push({ id: exit, a: (a - 1) * 100, b: (b - 1) * 100 })
  }
  return result
}

export function historyRows(summary: ValidationSummary) {
  const rows = new Map<string, Pick<DayStats,"day"|"board"> & Partial<DayStats>>()
  for (const item of [...(summary.tracked || []), ...summary.batches]) {
    rows.set(item.day + item.board, item)
  }
  return [...rows.values()].sort((a,b) => b.day.localeCompare(a.day) || a.board.localeCompare(b.board))
}
