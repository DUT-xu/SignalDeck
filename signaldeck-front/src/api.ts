import type { Credentials, LoginUser, BaseResponse } from './types/account'
import type { MarketEndpoints, MarketResult } from './types/market'

const retryMessage = '暂时无法完成操作，请稍后重试。'
const validationMessages = new Set([
  '账号长度过短',
  '密码长度过短',
  '两次输入的密码不一致',
  '账号重复',
  '用户不存在或密码错误',
])


export function userApi(path: 'get/login'): Promise<LoginUser | null>
export function userApi(path: 'login', body: Credentials): Promise<LoginUser>
export function userApi(path: 'register', body: Credentials & {checkPassword: string}): Promise<number | string>
export function userApi(path: 'logout', body: Record<string, never>): Promise<boolean | null>
export async function userApi(path: string, body?: object) {
  let result: BaseResponse<LoginUser | number | string | boolean>
  try {
    const res = await fetch('/api/user/' + path, {
      credentials: 'include',
      cache: 'no-store',
      signal: AbortSignal.timeout(10000),
      ...(body
        ? {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body),
          }
        : {}),
    })
    if (res.status >= 500) throw new Error(retryMessage)
    // Keep snowflake identifiers exact, even on backends returning JSON numbers.
    result = JSON.parse(
      (await res.text()).replace(/("id"\s*:\s*)(\d{16,})(?=[,}])/g, '$1"$2"'),
    )
  } catch {
    throw new Error(retryMessage)
  }
  if (result?.code === 40100 && ['get/login', 'logout'].includes(path))
    return null
  if (result?.code === 40000 && result.message && validationMessages.has(result.message))
    throw new Error(result.message)
  if (result?.code !== 0) throw new Error(retryMessage)
  return result.data
}

const MARKET_BATCH_SIZE = 20

// 自选数量与单次请求上限独立。分批依次查询，避免占满后端工作线程。
export function marketApi<K extends keyof MarketEndpoints>(path: K, params: MarketEndpoints[K]['params'], signal: AbortSignal): Promise<MarketResult<K>>
export async function marketApi(path: keyof MarketEndpoints, params: Record<string, string | number>, signal: AbortSignal) {
  if (path === 'quotes' || path === 'industries') {
    const codes = (params as { codes: string }).codes.split(',')
    if (codes.length > MARKET_BATCH_SIZE) {
      const parts = []
      for (let i = 0; i < codes.length; i += MARKET_BATCH_SIZE) {
        signal.throwIfAborted()
        const batch = codes.slice(i, i + MARKET_BATCH_SIZE).join(',')
        parts.push(await requestMarket(path, { ...params, codes: batch }, signal))
      }
      return path === 'industries'
        ? Object.assign({}, ...parts)
        : { items: parts.flatMap((part) => part.items) }
    }
  }
  return requestMarket(path, params, signal)
}

// 行情接口使用与登录相同的 Session，只向页面暴露可操作的提示。
async function requestMarket(path: keyof MarketEndpoints, params: Record<string, string | number>, signal: AbortSignal) {
  // 浏览器构造查询串时会把 page、size 和 limit 等数字转换为字符串。
  const url = '/api/market/' + path + '?' + new URLSearchParams(params as Record<string, string>)
  const res = await fetch(url, {
    credentials: 'include',
    cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(12000)]),
  })
  if (res.status === 401) throw new Error('expired')
  if (!res.ok) throw new Error('unavailable')
  const result = await res.json()
  if (result?.code === 40100) throw new Error('expired')
  if (result?.code !== 0 || result.data == null) throw new Error('unavailable')
  return result.data
}
