import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { marketApi } from './api'
import { createMarketPolling } from './marketPolling'
import { series, stocks } from './market'
import { matchesSectorQuery, previewSectors, sectorPage } from './sectors'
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
  const status = reactive({ overview: '', quotes: '', bars: '', search: '', sectors: '' })
  const sectorQuery = ref({ tag: 'industry', sort: 'changePct', order: 'desc', page: 1, size: 6 })
  const sectors = ref(null)
  const heatmap = ref(false)
  const results = ref([])
  const rows = ref([])
  const panel = ref(''),
    query = ref('')
  const snapshots = ref({}),
    quotes = ref({})
  const industries = ref({})
  const chartStale = ref(false)
  const controllers = new Map()
  const trends = reactive(new Map())

  // 各区域独立取消过时请求，避免切换标的、周期或搜索词后旧响应覆盖新结果。
  async function load(path, params, apply, quiet = false, endpoint = path) {
    controllers.get(path)?.abort()
    const controller = new AbortController()
    controllers.set(path, controller)
    if (!quiet) status[path] = 'loading'
    try {
      const data = await marketApi(endpoint, params, controller.signal)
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
      industry: isIndex(code) ? '指数' : industries.value[code]?.join('、'),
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
    tab.value === '资讯' ? undefined : tab.value === '行情'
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
    if (tab.value !== '自选股') return ''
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
  function rememberTrend({ code, to }, bars, stale) {
    if (!watched.value.includes(code)) return
    // 小图已取回完整前复权日线，切换股票时可直接绘制，不重复请求。
    trends.set(code, {
      points: dailyTrend(bars),
      bars: stale ? null : bars,
      to,
      time: Date.now(),
    })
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
          if (!controller.signal.aborted)
            rememberTrend(params, candles(data, params), data.stale)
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
  function loadSectors() {
    if (tab.value !== '行情') return
    // 两种视图共用取消信号，保留列表的排序与页码，热力图仅请求分类。
    const params = heatmap.value ? { tag: sectorQuery.value.tag } : sectorQuery.value
    if (preview) {
      sectors.value = previewSectors(params)
      return
    }
    return load('sectors', params, (data) => {
      const result = sectorPage(data, params)
      // 可用报价数减少时，原来的末页可能已不存在。
      if (params.page) {
        const last = Math.max(1, Math.ceil(result.total / params.size))
        if (params.page > last) {
          sectorQuery.value = { ...params, page: last }
          return
        }
      }
      sectors.value = result
    }, matchesSectorQuery(sectors.value, params), heatmap.value ? 'sectors/heatmap' : 'sectors')
  }
  watch([tab, sectorQuery, heatmap], ([active]) => {
    controllers.get('sectors')?.abort()
    if (active !== '行情') return
    loadSectors()
  })

  // 仅查询自选列表里的个股，不随当前选中项或 30 秒报价轮询重复加载。
  const industryCodes = computed(() => tab.value === '自选股'
    ? watched.value.filter((code) => !isIndex(code)).join(',')
    : '')
  function loadIndustries() {
    const codes = industryCodes.value
    if (!codes) {
      controllers.get('industries')?.abort()
      return
    }
    return load('industries', { codes }, (data) => {
      industries.value = data
    }, true)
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
      chartStale.value = false
      const cached = trends.get(params.code)
      if (
        params.interval === '1d' && params.adjust === 'forward' &&
        cached?.bars?.length && cached.to === params.to &&
        Date.now() - cached.time < HISTORY_TTL
      ) {
        // 即使命中缓存也要取消上一个请求，防止晚到的响应覆盖当前标的。
        controllers.get('bars')?.abort()
        rows.value = cached.bars
        status.bars = ''
        lastHistory = cached.time
        return
      }
      rows.value = []
    }
    return load(
      'bars',
      params,
      (data) => {
        rows.value = candles(data, params)
        if (params.interval === '1d' && params.adjust === 'forward')
          rememberTrend(params, rows.value, data.stale)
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

  let lastHistory = 0
  // 盘中报价按 30 秒轮询；K 线与服务端 5 分钟缓存同步，手动刷新不受交易时段限制。
  function refresh(manual = true) {
    if (preview || document.hidden) return
    if (!controllers.has('overview')) loadOverview(true)
    if (!controllers.has('sectors')) loadSectors()
    if (!controllers.has('quotes')) loadQuotes(true)
    if (manual && !controllers.has('industries')) loadIndustries()
    if (
      !controllers.has('bars') &&
      (manual || Date.now() - lastHistory >= HISTORY_TTL)
    ) {
      lastHistory = Date.now()
      loadHistory(true)
    }
    if (!controllers.has('trends')) loadTrends()
  }
  if (preview) {
    loadSectors()
  } else {
    const polling = createMarketPolling(
      (signal) => marketApi('trading-day', {}, signal),
      () => refresh(false),
      expire,
    )
    function resume() {
      if (document.hidden || tab.value === '资讯') polling.pause()
      else polling.schedule(true)
    }
    watch(tab, (next, previous) => {
      if (next === '资讯') polling.pause()
      else if (previous === '资讯' && !document.hidden) {
        loadOverview(true)
        polling.schedule()
      }
    })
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
    watch(industryCodes, loadIndustries)
    watch(trendCodes, () => loadTrends())
    watch(
      [selectedCode, period, adjust],
      () => {
        lastHistory = Date.now()
        loadHistory()
      },
      { immediate: true },
    )
    let mounted = true
    onMounted(() => {
      // 优先加载三大指数与主图，避免冷启动时同时争用上游的两个请求名额。
      loadOverview().then(() => {
        if (mounted && !controllers.has('sectors') && !sectors.value) loadSectors()
      })
      if (!document.hidden) polling.schedule()
      document.addEventListener('visibilitychange', resume)
    })
    onUnmounted(() => {
      mounted = false
      polling.pause()
      document.removeEventListener('visibilitychange', resume)
      controllers.forEach((c) => c.abort())
    })
  }
  return {
    preview,
    sectors,
    heatmap,
    sectorQuery,
    loadSectors,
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
