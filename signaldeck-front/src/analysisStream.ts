import type { AnalysisEvent } from './types/analysis'
// 兼容模型按约定返回的纯文本拒答。只暂存匹配的开头，正常报告仍逐片显示。
const refusal = '请围绕该股票的技术面提问'

// POST SSE 不能依赖网络包边界，中文和单个事件都可能被拆到两次读取中。
export async function readAnalysis(response: Response, receive: (...args: AnalysisEvent) => void) {
  if (response.status === 401) throw new Error('expired')
  if (!response.headers.get('content-type')?.includes('text/event-stream')) {
    const body = await response.json().catch(() => null)
    throw new Error(body?.code === 40100 ? 'expired' : 'unavailable')
  }
  const reader = response.body!.pipeThrough(new TextDecoderStream()).getReader()
  let pending = ''
  let prefix: string | null = ''
  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) throw new Error('incomplete')
      pending = (pending + value).replaceAll('\r\n', '\n')
      let boundary
      while ((boundary = pending.indexOf('\n\n')) >= 0) {
        const lines = pending.slice(0, boundary).split('\n')
        pending = pending.slice(boundary + 2)
        const event = lines.find(line => line.startsWith('event:'))?.slice(6).trim()
        const data = lines.filter(line => line.startsWith('data:')).map(line => line.slice(5).trimStart()).join('\n')
        if (!event) continue
        if (event === 'delta' && prefix !== null) {
          prefix += JSON.parse(data)
          if (refusal.startsWith(prefix.replace(/[\s。.!！“”"]/gu, ''))) continue
          receive('delta', prefix)
          prefix = null
          continue
        }
        if (event === 'done' && prefix) {
          if (prefix.replace(/[\s。.!！“”"]/gu, '') === refusal) {
            receive('unsupported', '')
            return
          }
          receive('delta', prefix)
        }
        if (event === 'facts' || event === 'charts' || event === 'delta') receive(event, JSON.parse(data))
        else if (event === 'status' || event === 'done' || event === 'failure' || event === 'unsupported' || event === 'fallback') receive(event, data)
        if (['done', 'failure', 'unsupported', 'fallback'].includes(event)) return
      }
    }
  } finally {
    await reader.cancel().catch(() => {})
  }
}
