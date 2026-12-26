import type { FinancialFacts } from './types/selection'
// 只比较有值的同口径指标。先描述实际变化，再说明同行位置，避免把降幅较小误读成增长。
export function financialSummary(facts: FinancialFacts, medians: Record<string, number>) {
  const strengths = []
  const risks = [...facts.notes]
  for (const [key, label] of [['revenue', '营收'], ['profit', '归母净利润']] as const) {
    const value = facts[key]
    if (value == null) continue
    if (value < 0) risks.push(label + '同比下降 ' + Math.abs(value).toFixed(2) + '%')
    else if (value > 0 && medians[key] != null && value > medians[key])
      strengths.push(label + '同比增长 ' + value.toFixed(2) + '%，增速高于行业中位数')
  }
  if (medians.roe != null && facts.roe > medians.roe && facts.roe > 0)
    strengths.push('扣非加权 ROE 高于行业中位数')
  if (medians.debt != null && facts.debt < medians.debt)
    strengths.push('资产负债率低于行业中位数')
  if (facts.cashRatio != null && facts.cashRatio >= 0 && facts.cashRatio < 1)
    risks.push('经营现金流净额低于同期净利润')
  return { strengths: strengths.slice(0,2), risks }
}
