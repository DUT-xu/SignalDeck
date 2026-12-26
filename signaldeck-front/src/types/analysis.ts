export interface TechnicalRequest {
  code: string
  focus: 'overview' | 'volume' | 'levels' | 'risk'
}
export interface ExplainRequest {
  runId: string
  code: string
  combined: boolean
}
export interface AnalysisCandle {
  date: string
  open: number
  high: number
  low: number
  close: number
  volume: number | null
}
export interface PeriodMetrics {
  截至: string
  BOLL上轨?: number
  BOLL下轨?: number
  成交量相对前5期均量倍数?: number
  MACD柱?: number
  DIF?: number
  DEA?: number
  K?: number
  D?: number
  RSI14?: number
  有效根数: number
  开: number
  高: number
  低: number
  收: number
  成交量股: number | null
  成交额元: number | null
  // 不同周期可计算的技术指标数量不同。
  [indicator: string]: string | number | null | undefined
}
export interface AnalysisFacts {
  标的: string
  分析日期: string
  口径: string
  日线: PeriodMetrics
  周线: PeriodMetrics | '暂无可用数据'
  月线: PeriodMetrics | '暂无可用数据'
  未复权快照: {
    最新价: number | null
    '涨跌幅%': number | null
    时间: string | null
    故障回退: boolean
  } | '暂不可用'
}
export interface AnalysisEvents {
  facts: AnalysisFacts
  charts: Partial<Record<'日线' | '周线' | '月线', AnalysisCandle[]>>
  delta: string
  status: string
  done: string
  failure: string
  fallback: string
  unsupported: string
}
// 使用可辨识元组，回调判断 event 时一并收窄对应的 data 类型。
export type AnalysisEvent = {
  [K in keyof AnalysisEvents]: [event: K, data: AnalysisEvents[K]]
}[keyof AnalysisEvents]
