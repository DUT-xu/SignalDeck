import type { CandleRow } from './types/ui'
import { movingAverage } from './market.ts'

// 保留完整历史计算指标，绘图时再截取最近 60 根。缺失价格用 null 断开曲线。
export function bands(rows: CandleRow[]) {
  const mid = movingAverage(rows, 20)
  // 布林带半宽取 20 根收盘价总体标准差的两倍，分母与均线窗口一致。
  const width = mid.map((mean, i) => {
    if (mean == null) return null
    let squares = 0
    for (let j = i - 19; j <= i; j++) squares += (Number(rows[j]!.candle[1]) - mean) ** 2
    return 2 * Math.sqrt(squares / 20)
  })
  return {
    MID: mid,
    UPPER: mid.map((v, i) => v == null ? null : v + width[i]!),
    LOWER: mid.map((v, i) => v == null ? null : v - width[i]!),
  }
}

export function macd(rows: CandleRow[]) {
  const DIF = [], DEA = [], MACD = []
  let fast = 0, slow = 0, signal = 0, count = 0
  for (const { candle: [, close] } of rows) {
    if (close === '-' || !Number.isFinite(close)) count = 0
    else {
      // 首个收盘价初始化两条 EMA。重新遇到有效数据时从头预热。
      fast = count ? fast + (close - fast) * 2 / 13 : close
      slow = count ? slow + (close - slow) * 2 / 27 : close
      signal = count ? signal + (fast - slow - signal) * 2 / 10 : 0
      count++
    }
    // 连续 26 根后展示 DIF，再积累 9 个有效 DIF 才展示 DEA 和柱线。预热期间保留下标。
    DIF.push(count >= 26 ? fast - slow : null)
    DEA.push(count >= 34 ? signal : null)
    MACD.push(count >= 34 ? 2 * (fast - slow - signal) : null)
  }
  return { DIF, DEA, MACD }
}

export function kdj(rows: CandleRow[]) {
  const K: (number|null)[] = [], D: (number|null)[] = [], J: (number|null)[] = []
  let k = 50, d = 50, count = 0
  rows.forEach(({ candle: [, close, low, high] }, i) => {
    if ([close, low, high].every(Number.isFinite) && low <= high) count++
    else {
      count = 0
      k = d = 50
    }
    if (count >= 9) {
      const window = rows.slice(i - 8, i + 1)
      const min = Math.min(...window.map(r => Number(r.candle[2])))
      const max = Math.max(...window.map(r => Number(r.candle[3])))
      // 九根 K 线的最高价和最低价重合时没有可用价差，取中性值 50，避免除零。
      const rsv = max === min ? 50 : (Number(close) - min) * 100 / (max - min)
      k = (2 * k + rsv) / 3
      d = (2 * d + k) / 3
    }
    K.push(count >= 9 ? k : null)
    D.push(count >= 9 ? d : null)
    J.push(count >= 9 ? 3 * k - 2 * d : null)
  })
  return { K, D, J }
}

// Wilder 平滑。先取 n 次价差的均值，再逐根递推，完全横盘按中性值 50 处理。
export function rsi(rows: CandleRow[], n: number) {
  let last = NaN, gain = 0, loss = 0, count = 0
  return rows.map(({ candle: [, close] }) => {
    const diff = close !== '-' && Number.isFinite(close) && Number.isFinite(last) ? close - last : NaN
    last = close === '-' ? NaN : close
    if (!Number.isFinite(diff)) {
      count = gain = loss = 0
      return null
    }
    const up = Math.max(diff, 0), down = Math.max(-diff, 0)
    if (++count <= n) {
      gain += up / n
      loss += down / n
      if (count < n) return null
    } else {
      gain += (up - gain) / n
      loss += (down - loss) / n
    }
    return gain + loss === 0 ? 50 : 100 * gain / (gain + loss)
  })
}

export function subIndicator(rows: CandleRow[], name: string): Record<string,(number|null)[]> {
  if (name === 'MACD') return macd(rows)
  if (name === 'KDJ') return kdj(rows)
  if (name === 'RSI') return { RSI6: rsi(rows, 6), RSI12: rsi(rows, 12), RSI24: rsi(rows, 24) }
  return {}
}
