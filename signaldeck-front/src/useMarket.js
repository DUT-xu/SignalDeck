import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { marketApi } from './api'
import { series, stocks } from './market'
import {
  instruments,
  indices,
  isIndex,
  normalizeCodes,
  barQuery,
  candles,
  points,
  dailyTrend,
} from './quotes'

const HISTORY_TTL = 5 * 60 * 1000

function stored(key, fallback) {
  try {
    return JSON.parse(localStorage.getItem(key)) ?? fallback
  } catch {
    return fallback
  }
}

export function useMarket(user, expire) {
  const preview = !user
  const storageKey = 'sd.watch.' + (user?.id ?? 'guest')
  const catalog = preview ? stocks : instruments
  const initial = stored(storageKey, null)
  const saved = Array.isArray(initial)
    ? initial
    : catalog.slice(3, 8).map((s) => s.code)
  const watched = ref(preview ? saved : normalizeCodes(saved))
  const names = reactive({
    ...Object.fromEntries(catalog.map((s) => [s.code, s.name])),
    ...stored(storageKey + '.names', {}),
  })
  // 导航与临时弹窗独立，两个页面分别保留最近查看的标的。
  const tab = ref('行情')
  const indexCode = ref(catalog[0].code)
  const watchCode = ref()
  const period = ref(1)
  const adjust = ref('forward')
  const status = reactive({ overview: '', quotes: '', bars: '', search: '' })
  const results = ref([])
  const rows = ref([])
  const panel = ref(''),
    query = ref('')
  const snapshots = ref({}),
    quotes = ref({})
  const chartStale = ref(false)
  const controllers = new Map()
  const trends = reactive(new Map())

  // 各区域独立取消过时请求，避免切换标的、周期或搜索词后旧响应覆盖新结果。
  async function load(path, params, apply, quiet = false) {
    controllers.get(path)?.abort()
    const controller = new AbortController()
    controllers.set(path, controller)
    if (!quiet) status[path] = 'loading'
    try {
      const data = await marketApi(path, params, controller.signal)
      if (controller.signal.aborted) return
      apply(data)
      status[path] = ''
    } catch (error) {
      if (controller.signal.aborted) return
      if (error.message === 'expired') return expire()
      status[path] = 'error'
    } finally {
      if (controllers.get(path) === controller) controllers.delete(path)
    }
  }

  function mapQuotes(data) {
    const records = {}
    for (const item of data.items) {
      if (item.name) names[item.thscode] = item.name
      records[item.thscode] = {
        price: item.lastPrice,
        delta: item.change,
        change: item.changePct,
        time: item.snapshotTime,
        stale: item.stale,
        points: points((item.recentCloses || []).slice(-20).map((row) => row.close)),
      }
    }
    return records
  }

  function instrument(code) {
    if (preview) {
      const stock = stocks.find((s) => s.code === code)
      if (!stock) return
      return {
        ...stock,
        delta: stock.price - stock.price / (1 + stock.change / 100),
        points: dailyTrend(series(stock, 1)),
      }
    }
    const source = isIndex(code) ? 'overview' : 'quotes'
    const data = (isIndex(code) ? snapshots : quotes).value[code]
    return {
      code,
      name: names[code] || code,
      ...data,
      points: data?.points || trends.get(code)?.points,
      stale: data?.stale || Boolean(data && status[source] === 'error'),
    }
  }
  const overview = computed(() =>
    (preview ? stocks.slice(0, 3) : indices).map((s) => instrument(s.code)),
  )
  const list = computed(() => watched.value.map(instrument).filter(Boolean))
  const selectedCode = computed(() =>
    tab.value === '行情'
      ? indexCode.value
      : watchCode.value ?? list.value[0]?.code,
  )
  const selected = computed(() =>
    selectedCode.value ? instrument(selectedCode.value) : null,
  )
  const matches = computed(() => {
    if (preview)
      return stocks.filter((s) =>
        (s.name + s.code).includes(query.value.trim()),
      )
    if (!query.value.trim()) return list.value
    return results.value
  })
  const stockCodes = computed(() => {
    if (tab.value === '行情') return ''
    const codes = new Set([...watched.value, selectedCode.value])
    return [...codes].filter((c) => c && !isIndex(c)).join(',')
  })
  const chartRows = computed(() =>
    preview && selected.value ? series(selected.value, period.value) : rows.value,
  )

  // 快照不带个股历史。选中股票的前复权日线直接复用主图，其他股票分两路补齐。
  const trendCodes = computed(() => {
    if (tab.value !== '自选股') return ''
    const shared = period.value === 1 && adjust.value === 'forward'
    return watched.value
      .filter((code) => !isIndex(code) && !(shared && code === selectedCode.value))
      .join(',')
  })
  function rememberTrend(code, bars) {
    if (!watched.value.includes(code)) return
    trends.set(code, { points: dailyTrend(bars), time: Date.now() })
  }
  async function loadTrends() {
    controllers.get('trends')?.abort()
    controllers.delete('trends')
    const queue = trendCodes.value.split(',').filter((code) =>
      code && !quotes.value[code]?.points &&
      Date.now() - (trends.get(code)?.time ?? 0) >= HISTORY_TTL,
    )
    if (!queue.length) return
    const controller = new AbortController()
    controllers.set('trends', controller)
    async function worker() {
      while (queue.length && !controller.signal.aborted) {
        const code = queue.shift()
        const params = barQuery(code, 1, 'forward')
        try {
          const data = await marketApi('bars', params, controller.signal)
          if (!controller.signal.aborted) rememberTrend(code, candles(data, params))
        } catch (error) {
          if (controller.signal.aborted) return
          if (error.message === 'expired') {
            controller.abort()
            return expire()
          }
          // 单只股票的小图失败不影响报价和主图，下一轮再重试。
          trends.delete(code)
        }
      }
    }
    await Promise.all([worker(), worker()])
    if (controllers.get('trends') === controller) controllers.delete('trends')
  }

  function loadOverview(quiet = false) {
    return load(
      'overview',
      {},
      (data) => {
        snapshots.value = mapQuotes(data)
      },
      quiet,
    )
  }
  function loadQuotes(quiet = false) {
    if (!stockCodes.value) {
      controllers.get('quotes')?.abort()
      quotes.value = {}
      status.quotes = ''
      return
    }
    const params = { codes: stockCodes.value }
    return load(
      'quotes',
      params,
      (data) => {
        quotes.value = mapQuotes(data)
      },
      quiet,
    )
  }
  function loadHistory(quiet = false) {
    if (!selectedCode.value) {
      controllers.get('bars')?.abort()
      rows.value = []
      status.bars = ''
      chartStale.value = false
      return
    }
    const params = barQuery(selectedCode.value, period.value, adjust.value)
    if (!quiet) {
      rows.value = []
      chartStale.value = false
    }
    return load(
      'bars',
      params,
      (data) => {
        rows.value = candles(data, params)
        if (params.interval === '1d' && params.adjust === 'forward')
          rememberTrend(params.code, rows.value)
        chartStale.value = !!data.stale
      },
      quiet,
    )
  }

  function toggle(s) {
    const i = watched.value.indexOf(s.code)
    if (i < 0) {
      if (!preview && watched.value.length >= 20) return
      watched.value.push(s.code)
    } else {
      watched.value.splice(i, 1)
      trends.delete(s.code)
      if (watchCode.value === s.code) watchCode.value = undefined
    }
    localStorage.setItem(storageKey, JSON.stringify(watched.value))
    if (!preview)
      localStorage.setItem(
        storageKey + '.names',
        JSON.stringify(
          Object.fromEntries(watched.value.map((c) => [c, names[c]])),
        ),
      )
  }
  function switchTab(name) {
    tab.value = name
    query.value = ''
    panel.value = ''
  }
  function select(s, target) {
    // 从自选列表点选已收藏的指数时留在当前页，搜索则按标的类型跳转。
    if (target !== '自选股' && overview.value.some((index) => index.code === s.code)) {
      indexCode.value = s.code
      switchTab('行情')
    } else {
      watchCode.value = s.code
      switchTab('自选股')
    }
  }

  let timer,
    lastHistory = 0
  // 报价按 30 秒轮询；K 线与服务端 5 分钟缓存同步，切换标的或手动刷新时立即查询。
  function refresh(manual = true) {
    if (preview || document.hidden) return
    if (!controllers.has('overview')) loadOverview(true)
    if (!controllers.has('quotes')) loadQuotes(true)
    if (
      !controllers.has('bars') &&
      (manual || Date.now() - lastHistory >= HISTORY_TTL)
    ) {
      lastHistory = Date.now()
      loadHistory(true)
    }
    if (!controllers.has('trends')) loadTrends()
  }
  function schedule() {
    clearInterval(timer)
    if (!document.hidden) timer = setInterval(() => refresh(false), 30000)
  }
  function resume() {
    schedule()
    if (!document.hidden) refresh(false)
  }
  if (!preview) {
    watch([panel, query], ([active, text], _, cleanup) => {
      results.value = []
      status.search = ''
      controllers.get('search')?.abort()
      const q = text.trim()
      if (!['搜索', '管理自选股'].includes(active) || !q) return
      status.search = 'loading'
      const delay = setTimeout(
        () =>
          load('search', { q, limit: 10 }, (data) => {
            results.value = data.map((s) => {
              names[s.thscode] = s.name || s.thscode
              return { code: s.thscode, name: names[s.thscode] }
            })
          }),
        300,
      )
      cleanup(() => clearTimeout(delay))
    })
    watch(stockCodes, () => loadQuotes(), { immediate: true })
    watch(trendCodes, () => loadTrends())
    watch(
      [selectedCode, period, adjust],
      () => {
        lastHistory = Date.now()
        loadHistory()
      },
      { immediate: true },
    )
    onMounted(() => {
      loadOverview()
      schedule()
      document.addEventListener('visibilitychange', resume)
    })
    onUnmounted(() => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', resume)
      controllers.forEach((c) => c.abort())
    })
  }
  return {
    preview,
    tab,
    switchTab,
    watched,
    selected,
    period,
    adjust,
    panel,
    query,
    status,
    list,
    matches,
    overview,
    chartRows,
    chartStale,
    toggle,
    select,
    refresh,
    loadHistory,
  }
}
