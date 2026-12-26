const MINUTE = 60_000
const DAY = 24 * 60 * MINUTE
const SHANGHAI_OFFSET = 8 * 60 * MINUTE
const MORNING = (9 * 60 + 15) * MINUTE
const NOON = (11 * 60 + 30) * MINUTE
const AFTERNOON = 13 * 60 * MINUTE
const CLOSE = 15 * 60 * MINUTE

// 与后端快照缓存一致，从集合竞价开始。按上海时间计算，不依赖浏览器所在时区。
function session(now: number, holiday?: number) {
  const local = now + SHANGHAI_OFFSET
  const day = Math.floor(local / DAY)
  const time = local % DAY
  const weekday = new Date(local).getUTCDay()
  if (weekday !== 0 && weekday !== 6 && day !== holiday) {
    if (time < MORNING) return { day, delay: MORNING - time }
    if (time < NOON || (time >= AFTERNOON && time < CLOSE)) return { day, delay: 0 }
    if (time < AFTERNOON) return { day, delay: AFTERNOON - time }
  }
  const days = weekday === 5 ? 3 : weekday === 6 ? 2 : 1
  return { day, delay: days * DAY + MORNING - time }
}

// 首屏和手动刷新由页面负责。休市只留一个唤醒计时器，恢复前台时重新判断。
export function createMarketPolling(checkTradingDay: (signal: AbortSignal) => Promise<boolean>, refresh: () => void, expire: () => void) {
  let timer: number, pending: AbortController | undefined, checkedDay: number | undefined, holiday: number | undefined
  let retryAt = 0

  function pause() {
    clearTimeout(timer)
    pending?.abort()
    pending = undefined
  }

  async function schedule(immediate = false) {
    pause()
    const { day, delay } = session(Date.now(), holiday)
    if (delay || !immediate) {
      timer = setTimeout(() => schedule(true), delay || 30_000)
      return
    }

    if (day !== checkedDay && Date.now() >= retryAt) {
      const request = new AbortController()
      pending = request
      try {
        const trading = await checkTradingDay(request.signal)
        if (request.signal.aborted) return
        if (typeof trading !== 'boolean') throw new Error('invalid trading day')
        checkedDay = day
        if (!trading) holiday = day
      } catch (error) {
        if (request.signal.aborted) return
        if ((error as Error).message === 'expired') return expire()
        // 日历暂不可用时沿用工作日时段，五分钟后重试，避免盘中长时间停更。
        retryAt = Date.now() + 5 * MINUTE
      }
      pending = undefined
    }

    // 日历请求或设备休眠可能跨过午休、收盘或日期边界。
    const current = session(Date.now(), holiday)
    if (current.day === day && !current.delay) refresh()
    schedule()
  }
  return { schedule, pause }
}
