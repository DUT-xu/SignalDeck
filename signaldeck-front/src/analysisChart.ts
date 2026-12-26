import type { AnalysisCandle, PeriodMetrics } from './types/analysis'
import type { CandleRow } from './types/ui'
import { price } from './market.ts'

export const periods = ['日线', '周线', '月线'] as const

// 只绘制与本次指标同源、同一截止日期的 K 线。旧版服务或缺失周期仍可阅读文字报告。
export function chartRows(candles?: AnalysisCandle[], facts?: PeriodMetrics): CandleRow<number>[] {
  if (!Array.isArray(candles) || candles.length < 2 || candles.length !== facts?.有效根数 ||
      candles.at(-1)!.date !== facts.截至 || candles.at(-1)!.close !== facts.收) return []
  if (!candles.slice(-60).every(c => [c.open, c.close, c.low, c.high].every(Number.isFinite))) return []
  return candles.map(c => ({
    label: c.date, candle: [c.open, c.close, c.low, c.high], volume: c.volume,
  }))
}

// 解读固定在最后一根已完成的 K 线上，十字线移动只改变图例读数。
export function chartGuide(data: PeriodMetrics, overlay: string, indicator: string) {
  const close = data.收
  const compare = (a: number, b: number) => a > b ? '高于' : a < b ? '低于' : '等于'
  let main = ''
  if (overlay === '区间' && Number.isFinite(data.近20期最高) && Number.isFinite(data.近20期最低)) {
    const date = (value: unknown) => value ? '（' + value + '）' : ''
    main = '近 20 期内，上方虚线标出最高价 ' + price(data.近20期最高) + date(data.近20期最高日期) +
      '，下方虚线标出最低价 ' + price(data.近20期最低) + date(data.近20期最低日期) + '。'
  } else if (overlay === 'BOLL' && Number.isFinite(data.BOLL上轨!) && Number.isFinite(data.BOLL下轨!)) {
    const pos = close > data.BOLL上轨! ? '高于上轨' : close < data.BOLL下轨! ? '低于下轨' : '位于上下轨之间'
    main = '收盘价 ' + price(close) + ' ' + pos + '。布林带展示价格围绕 20 期均线的波动范围。'
  } else if (overlay === 'MA') {
    const n = [20, 10, 5].find(n => Number.isFinite(data['MA' + n]))
    if (n) {
      const ma = data['MA' + n] as number
      const position = price(close) === price(ma) ? '接近' : compare(close, ma)
      main = '收盘价 ' + price(close) + ' ' + position + ' MA' + n + '（近 ' + n + ' 期平均收盘价 ' + price(ma) + '）。'
    }
  }
  const ratio = data.成交量相对前5期均量倍数
  let sub = ''
  if (indicator === 'VOL' && Number.isFinite(ratio)) {
    const diff = Math.round(Math.abs(ratio! - 1) * 1000) / 10
    sub = '最后一根量柱显示，成交量' + (diff ? '比前 5 期平均水平' + (ratio! > 1 ? '高 ' : '低 ') + diff + '%' : '与前 5 期平均水平基本持平') + '。'
  } else if (indicator === 'MACD' && Number.isFinite(data.MACD柱!)) {
    sub = '下方柱线表示两条动能线的差距。最新 DIF ' + compare(data.DIF!, data.DEA!) + ' DEA，柱线' +
      (data.MACD柱! === 0 ? '接近零轴' : data.MACD柱! > 0 ? '在零轴上方' : '在零轴下方') + '。'
  } else if (indicator === 'KDJ' && Number.isFinite(data.K!)) {
    sub = 'KDJ 的 K 值为 ' + price(data.K!) + '，' + compare(data.K!, data.D!) + ' D 值 ' + price(data.D!) + '。单看两线的位置无法确认刚刚发生交叉。'
  } else if (indicator === 'RSI' && Number.isFinite(data.RSI14!)) {
    sub = 'RSI14 为 ' + price(data.RSI14!) + '，' + compare(data.RSI14!, 50) + '中线 50。它反映近期上涨和下跌的相对力度。'
  }
  return [main || '当前历史数据不足，暂时无法对照这组指标。', sub].join('')
}
