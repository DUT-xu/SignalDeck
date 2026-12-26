// 使用成交额累计值做二分布局。每次沿长边切分，保持矩形面积与成交额成正比。
export function layoutTiles<T extends {turnover: number}>(rows: T[], width: number, height: number) {
  if (!rows.length || width <= 0 || height <= 0) return []
  const sums = [0]
  for (const row of rows) sums.push(sums.at(-1)! + row.turnover)
  const tiles: {row:T; x:number; y:number; w:number; h:number}[] = []
  function split(start: number, end: number, x: number, y: number, w: number, h: number) {
    if (end === start + 1) {
      tiles.push({ row: rows[start]!, x, y, w, h })
      return
    }
    const total = sums[end]! - sums[start]!
    // 分割点按累计成交额接近一半来选，左右至少各留一个板块，确保每次递归都缩小范围。
    const middle = sums[start]! + total / 2
    let i = start + 1
    while (i < end - 1 && Math.abs(sums[i + 1]! - middle) < Math.abs(sums[i]! - middle)) i++
    const fraction = (sums[i]! - sums[start]!) / total
    if (w >= h) {
      const left = w * fraction
      split(start, i, x, y, left, h)
      split(i, end, x + left, y, w - left, h)
    } else {
      const top = h * fraction
      split(start, i, x, y, w, top)
      split(i, end, x, y + top, w, h - top)
    }
  }
  split(0, rows.length, 0, 0, width, height)
  return tiles
}

export function byTurnover<T extends {code:string; turnover:number|null}>(items: T[]) {
  return items.filter((item): item is T & {turnover:number} => Number.isFinite(item.turnover) && item.turnover! > 0)
    .sort((a, b) => b.turnover - a.turnover || a.code.localeCompare(b.code))
}

// 涨跌幅已是百分数。采用固定色阶，使不同行业、不同刷新时刻的颜色可以直接比较。
export function heatLevel(change: number | null) {
  if (!Number.isFinite(change) || change === 0 || change === null) return 0
  const magnitude = Math.abs(change)
  return Math.sign(change) * (magnitude >= 3 ? 3 : magnitude >= 1 ? 2 : 1)
}
