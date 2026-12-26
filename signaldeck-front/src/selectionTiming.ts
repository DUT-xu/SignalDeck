import type { SelectionView, CombinedView } from './types/selection'
const shanghai = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})

export function selectionTiming(view: SelectionView | null, combined: Pick<CombinedView, 'publishedAt'> | null, now: number, loading?: boolean, error?: string) {
  const timestamp = (combined || view)?.publishedAt
  const updated = Number.isFinite(timestamp) ? shanghai.format(timestamp!) : '—'
  const status = (label: string, tone: string, next: string) => ({ label, tone, updated, next })
  if (error) return status('刷新失败', 'warning', '请稍后重试')
  if (view?.state === 'GENERATING') return status('榜单生成中', 'pending', '完成后自动展示')
  if (loading) return status('正在检查', 'pending', '正在确认')
  if (view?.state !== 'READY') {
    const label = ({ LOW_COVERAGE: '覆盖不足', BUSY: '任务繁忙' } as Record<string,string>)[view?.state ?? '']
    return status(label || '数据暂不可用', 'warning', '请稍后重试')
  }
  const cutoff = view.cutoffAt
  if (!Number.isFinite(cutoff)) return status('收盘数据', 'pending', '交易日 15:15 后可刷新')
  const day = shanghai.format(cutoff!).slice(0, 10)
  if (day !== shanghai.format(now).slice(0, 10) ||
      (view.tradingToday && now >= cutoff! && view.published!.date < day)) {
    return status('待检查', 'warning', '请刷新确认最新榜单')
  }
  const next = view.tradingToday && now < cutoff! ? '今日' : '下一交易日'
  return status('已更新', 'current', next + ' ' + shanghai.format(cutoff).slice(-5) + ' 后可刷新')
}
