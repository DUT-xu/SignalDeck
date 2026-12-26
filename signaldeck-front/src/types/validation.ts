import type { BoardDirectory } from './selection'
import type { RankingMode } from './selection'

export type Horizon = 1 | 5 | 10 | 20 | 60
export interface Tracked {
  board: string
  day: string
}
export interface Totals {
  count: number
  gain: number
  industry: number
  index: number
  drawdown: number
  positive: number
  beatIndustry: number
  beatIndex: number
}
export interface DayStats extends Tracked {
  mode: RankingMode
  samples: number
  missing: number
  v1Count: number
  v2Count: number
  paired: boolean
  totals: Record<string, Totals>
  lastExit: string | null
}
export interface ValidationMetrics {
  samples: number
  meanReturn: number
  meanIndustryExcess: number
  meanIndexExcess: number
  meanDrawdown: number
  positiveRate: number
  beatIndustryRate: number
  beatIndexRate: number
}
export interface ValidationSummary {
  horizon: Horizon
  tracked: Tracked[]
  batches: DayStats[]
  comparison: {
    batches: number
    pairedBatches: number
    samples: number
    missing: number
    groups: Record<string, ValidationMetrics>
    pairedV1: ValidationMetrics | null
    pairedV2: ValidationMetrics | null
    pairedReturnDelta: number | null
    pairedDrawdownDelta: number | null
  }
}
export interface Outcome {
  entry: string
  exit: string
  open: number
  close: number
  gain: number
  industryExcess: number
  indexExcess: number
  drawdown: number
}
export interface ValidationDetail {
  horizon: Horizon
  batch: Tracked & {
    id: string
    name: string
    technicalVersion: string
    combinedVersion: string | null
    period: string | null
    mode: RankingMode
    stocks: { code: string; name: string; technical: number; combined: number | null; v1: boolean; v2: boolean }[]
  }
  window: {
    checkedDay: string
    results: Record<string, Outcome>
    pending: Record<string, 'WAIT_ENTRY_OR_EXIT' | 'ENTRY_GAP' | 'PRICE_GAP' | 'BENCHMARK_GAP'>
  } | null
}
export interface ValidationRoutes {
  boards: BoardDirectory
  [path: `validation/statistics?${string}`]: ValidationSummary
  [path: `validation/batches/${string}/${string}?${string}`]: ValidationDetail
}
