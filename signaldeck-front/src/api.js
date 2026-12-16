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
    // Keep snowflake identifiers exact, even on backends returning JSON numbers.
    result = JSON.parse(
      (await res.text()).replace(/("id"\s*:\s*)(\d{16,})(?=[,}])/g, '$1"$2"'),
    )
  } catch {
    throw new Error('暂时无法连接登录服务，请检查后端是否运行后重试。')
  }
  if (result.code === 40100 && ['get/login', 'logout'].includes(path))
    return null
  if (result.code !== 0) throw new Error(result.message || '请求失败，请重试')
  return result.data
}
