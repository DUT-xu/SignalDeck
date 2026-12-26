import { marketApi } from './api.ts'

// 首次启动时行情快照可能早于名称目录返回。先批量查，再逐个核对缺失项。
export async function resolveStockNames(codes: string[], signal: AbortSignal, update: (code: string, name: string) => void, request = marketApi) {
  const missing = new Set(codes)
  function accept(item?: {name: string; thscode: string}) {
    const name = item?.name?.trim()
    if (!item || !name || name === item.thscode || !missing.delete(item.thscode)) return
    update(item.thscode, name)
  }
  try {
    const data = await request('quotes', { codes: codes.join(',') }, signal)
    if (signal.aborted) return
    data.items.forEach(accept)
  } catch (error) {
    if (signal.aborted) return
    if ((error as Error).message === 'expired') throw error
  }
  for (const code of missing) {
    if (signal.aborted) return
    try {
      const matches = await request('search', { q: code.slice(0, 6), limit: 10 }, signal)
      if (!signal.aborted) accept(matches.find(item => item.thscode === code))
    } catch (error) {
      if ((error as Error).message === 'expired') throw error
      // 行情服务不可用时停止追加请求，仍可按代码查看和分析。
      return
    }
  }
}
