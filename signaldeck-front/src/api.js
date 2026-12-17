const retryMessage = '暂时无法完成操作，请稍后重试。'
const validationMessages = new Set([
  '账号长度过短',
  '密码长度过短',
  '两次输入的密码不一致',
  '账号重复',
  '用户不存在或密码错误',
])

export async function userApi(path, body) {
  let result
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
  if (result?.code === 40000 && validationMessages.has(result.message))
    throw new Error(result.message)
  if (result?.code !== 0) throw new Error(retryMessage)
  return result.data
}

// 行情接口使用与登录相同的 Session，只向页面暴露可操作的提示。
export async function marketApi(path, params, signal) {
  // 自选满 20 只后仍可查看列表外的股票，每次请求最多传 20 个代码。
  if (path === 'quotes') {
    const codes = params.codes.split(',')
    if (codes.length > 20) {
      const parts = await Promise.all(
        [codes.slice(0, 20), codes.slice(20)].map((batch) =>
          marketApi(path, { codes: batch.join(',') }, signal),
        ),
      )
      return { items: parts.flatMap((part) => part.items) }
    }
  }
  const url = '/api/market/' + path + '?' + new URLSearchParams(params)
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
