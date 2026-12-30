type Snapshot = Omit<ScreenStock, 'name' | 'code'> & {closes: number[]}
import type { LoginUser } from './types/account'
import type { MarketEndpoints, MarketResult, Valuation, History, IndexBoard } from './types/market'
import type { CandleRow, StockId, ScreenStock, SectorQuery, SectorBoard } from './types/ui'
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { marketApi } from './api'
import { useWatchlist } from './useWatchlist'
import { useNavigation, type Tab } from './useNavigation'
import { createMarketPolling } from './marketPolling'
import { series, stocks } from './market'
import { matchesSectorQuery, previewSectors, sectorPage } from './sectors'
import {
  instruments,
  indexGroups,
  isIndex,
  listingBoard,
  normalizeCodes,
  barQuery,
  candles,
  points,
  dailyTrend,
} from './quotes'

const HISTORY_TTL = 5 * 60 * 1000
const OVERVIEW_DAYS = 30

function stored<T>(key: string, fallback: T): T {
  try {
    return JSON.parse(localStorage.getItem(key)!) ?? fallback
  } catch {
    return fallback
  }
}

export function useMarket(user: LoginUser | null, expire: () => void) {
  const preview = !user
  const storageKey = 'sd.watch.' + (user?.id ?? 'guest')
  const catalog = preview ? stocks : instruments
  const initial = stored<string[] | null>(storageKey, null)
  const watchlist = useWatchlist(user, storageKey, Array.isArray(initial) ? initial : null,
    stocks.filter(s => s.industry !== '指数').slice(0, 5).map(s => s.code), expire)
  const { watched, syncWatch } = watchlist
  const names = reactive<Record<string,string>>({
    ...Object.fromEntries(catalog.map((s) => [s.code, s.name])),
    ...stored(storageKey + '.names', {}),
  })
  // 导航与临时弹窗独立，两个页面分别保留最近查看的标的。
  const { tab, insight, channel } = useNavigation(user)
  // 分组只切换已加载的概览数据，每组各自记住选中的指数。
  const groups = indexGroups.map(group => ({
    name: group.name,
    codes: group.items.map(s => preview ? s.code.slice(0, 6) : s.code),
  }))
  const activeGroup = ref(0)
  // 每组分别记住当前指数，切回分组时主图和卡片共用同一份选择。
  const selections = ref(groups.map(group => group.codes[0]!))
  const indexCode = computed(() => selections.value[activeGroup.value])
  const watchCode = ref<string>()
  const period = ref(1)
  const adjust = ref<NonNullable<History["adjust"]>>('forward')
  const status = reactive<Record<string,string>>({ overview: '', quotes: '', bars: '', search: '', sectors: '' })
  const sectorQuery = ref<SectorQuery>({ tag: 'industry', sort: 'changePct', order: 'desc', page: 1, size: 6 })
  const sectors = ref<SectorBoard | null>(null)
  const indexBoard = ref<IndexBoard | null>(null)
  const heatmap = ref(false)
  const results = ref<StockId[]>([])
  const rows = ref<CandleRow[]>([])
  const valuation = ref<Valuation | null>(null)
  const panel = ref(''),
    query = ref('')
  const snapshots = ref<Record<string, Snapshot>>({}),
    quotes = ref<Record<string, Snapshot>>({})
  const industries = ref<Record<string,string[]>>({})
  const chartStale = ref(false)
  const controllers = new Map<string, AbortController>()
  const trends = reactive(new Map<string, {points:string; bars:CandleRow[] | null; to:string; time:number}>())

  // 各区域独立取消过时请求，避免切换标的、周期或搜索词后旧响应覆盖新结果。
  // path 标识页面上的请求区域，endpoint 标识实际接口。quiet 仅跳过加载提示，异常仍会更新状态。
  async function load<K extends keyof MarketEndpoints>(path: K, params: MarketEndpoints[K]["params"], apply: (data: MarketResult<K>) => void, quiet = false, endpoint: K = path) {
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
      if ((error as Error).message === 'expired') return expire()
      status[path] = 'error'
    } finally {
      if (controllers.get(path) === controller) controllers.delete(path)
    }
  }

  function mapQuotes(data: MarketResult<"quotes">) {
    const records: Record<string, Snapshot> = {}
    for (const item of data.items) {
      if (item.name) names[item.thscode] = item.name
      records[item.thscode] = {
        price: item.lastPrice,
        prevPrice: item.prevPrice,
        open: item.open,
        high: item.high,
        low: item.low,
        volume: item.volume,
        turnover: item.turnover,
        delta: item.change,
        change: item.changePct,
        time: item.snapshotTime,
        stale: item.stale,
        closes: (item.recentCloses ?? []).map(row => row.close).filter(Number.isFinite),
      }
    }
    return records
  }

  // 同一指数在市场概览展示 30 日，加入自选后按列表的 20 日口径重新绘制。
  function instrument(code: string, days = 20): ScreenStock | undefined {
    if (preview) {
      const stock = stocks.find((s) => s.code === code)
      if (!stock) return
      const daily = series(stock, 1, stock.industry === '指数' ? 60 : 140)
      const { candle: [open, , low, high], volume } = daily.at(-1)!
      const prevPrice = stock.price / (1 + stock.change / 100)
      return {
        ...stock,
        open, high, low, volume, prevPrice, turnover: volume! * stock.price,
        board: listingBoard(normalizeCodes([code])[0]),
        delta: stock.price - prevPrice,
        points: dailyTrend(daily, days),
        trendDays: days,
      }
    }
    const source = isIndex(code) ? 'overview' : 'quotes'
    const data = (isIndex(code) ? snapshots : quotes).value[code]
    const closes = data?.closes?.slice(-days)
    return {
      code,
      name: names[code] || code,
      board: listingBoard(code),
      industry: isIndex(code) ? '指数' : industries.value[code]?.join('、'),
      ...data,
      points: closes && closes.length >= 2 ? points(closes) : trends.get(code)?.points,
      trendDays: closes && closes.length >= 2 ? closes.length : days,
      stale: data?.stale || Boolean(data && status[source] === 'error'),
    }
  }
  const overview = computed(() =>
    groups[activeGroup.value]!.codes.map(code => instrument(code, OVERVIEW_DAYS)!),
  )
  const list = computed(() => watched.value.map(code => instrument(code)).filter(s => s != null))
  function rememberName(code: string, name: string) {
    if (watched.value.includes(code)) names[code] = name
  }
  // AI 洞察页独立搜索股票，加入时同步名称，避免切换到自选股前只显示代码。
  function addToWatchlist(stock: StockId) {
    if (watchlist.watchLocked.value || watchlist.watchFull.value || watched.value.includes(stock.code)) return false
    names[stock.code] = stock.name
    return watchlist.toggle(stock)
  }
  const selectedCode = computed(() =>
    ['资讯', 'AI洞察'].includes(tab.value) ? undefined : tab.value === '行情'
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
    // 请求只依赖代码集合，拖动排序无需重拉报价和行业信息。
    return [...codes].filter((c) => c && !isIndex(c)).sort().join(',')
  })
  const chartRows = computed(() =>
    preview && selected.value ? series(selected.value as typeof stocks[number], period.value,
      period.value && selected.value.industry !== '指数' ? 140 : undefined) : rows.value,
  )

  // 大列表只在行靠近可视区时加载小图，避免首次打开就请求 100 次历史行情。
  const visibleCodes = reactive(new Set())
  const observer = preview ? null : new IntersectionObserver((entries) => {
    for (const entry of entries) {
      const code = (entry.target as HTMLElement).dataset.code
      if (entry.isIntersecting && entry.target.isConnected) visibleCodes.add(code)
      else visibleCodes.delete(code)
    }
  })
  const vTrendRow = {
    mounted(el: HTMLElement) { observer?.observe(el) },
    unmounted(el: HTMLElement) {
      observer?.unobserve(el)
      visibleCodes.delete(el.dataset.code)
    },
  }
  const trendCodes = computed(() => {
    if (tab.value !== '自选股') return ''
    // 只有前复权日线能同时用于主图和列表走势。切到周月线或其他复权方式时仍需单独补日线。
    const shared = period.value === 1 && adjust.value === 'forward'
    return watched.value
      .filter((code) => visibleCodes.has(code) && !isIndex(code) && !(shared && code === selectedCode.value))
      .join(',')
  })
  function rememberTrend({ code, to }: ReturnType<typeof barQuery>, bars: CandleRow[], stale: boolean) {
    if (!watched.value.includes(code)) return
    // 小图已取回完整前复权日线，切换股票时可直接绘制，不重复请求。
    trends.set(code, {
      points: dailyTrend(bars),
      bars: stale ? null : bars,
      to,
      time: Date.now(),
    })
  }
  const trendRequests: number[] = []
  let trendTimer: number
  async function loadTrends() {
    clearTimeout(trendTimer)
    controllers.get('trends')?.abort()
    controllers.delete('trends')
    const queue = trendCodes.value.split(',').filter((code) =>
      code && !((quotes.value[code]?.closes.length ?? 0) >= 2) &&
      Date.now() - (trends.get(code)?.time ?? 0) >= HISTORY_TTL,
    )
    if (!queue.length) return
    const controller = new AbortController()
    controllers.set('trends', controller)
    async function worker() {
      while (queue.length && !controller.signal.aborted) {
        // 每分钟至多 30 次小图请求，为主图、快照和用户操作留出额度。
        const now = Date.now()
        while (trendRequests.length && trendRequests[0]! <= now - 60000) trendRequests.shift()
        if (trendRequests.length >= 30) {
          clearTimeout(trendTimer)
          trendTimer = setTimeout(loadTrends, trendRequests[0]! + 60000 - now)
          return
        }
        trendRequests.push(now)
        const code = queue.shift()!
        const params = barQuery(code, 1, 'forward')
        try {
          const data = await marketApi('bars', params, controller.signal)
          if (!controller.signal.aborted)
            rememberTrend(params, candles(data, params), data.stale)
        } catch (error) {
          if (controller.signal.aborted) return
          if ((error as Error).message === 'expired') {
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

  // 成分榜只跟随规模、特色两组当前选中的指数，复用行情的交易日调度和请求取消。
  const boardCode = computed(() => tab.value === '行情' && activeGroup.value > 0 ? indexCode.value : undefined)
  function loadIndexBoard() {
    const code = boardCode.value
    if (!code || preview) return
    return load('constituents', { code }, data => {
      if (data.code !== code) throw new Error('invalid index')
      indexBoard.value = data
    }, !!indexBoard.value)
  }
  watch(boardCode, (_, __, cleanup) => {
    indexBoard.value = null
    status.constituents = ''
    cleanup(() => controllers.get('constituents')?.abort())
    loadIndexBoard()
  })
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
      if ("page" in params && params.page) {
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
    ? watched.value.filter((code) => !isIndex(code)).sort().join(',')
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
  // 只请求当前查看的个股估值，切换股票时取消旧请求，不阻塞快照和主图。
  function loadValuation() {
    const code = selectedCode.value
    if (!code || isIndex(code)) return
    return load('valuation', { code }, (data) => {
      if (data.thscode === code) valuation.value = data
    })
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
      // 小图缓存只保存前复权日线。跨上海日期后即使缓存尚未过期，也要重新查询新的截止日。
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

  watch(() => [...watched.value], (codes, previous) => {
    // 首次进入时默认显示第一只。排序或置顶后仍保留原来的主图。
    if (tab.value === '自选股' && !watchCode.value && previous.length && codes.includes(previous[0]!)) {
      watchCode.value = previous[0]
    }
    for (const code of previous) {
      if (codes.includes(code)) continue
      trends.delete(code)
      if (watchCode.value === code) watchCode.value = undefined
    }
  })
  function switchTab(name: Tab) {
    tab.value = name
    query.value = ''
    panel.value = ''
  }
  function select(s: StockId, target?: string) {
    // 从自选列表点选已收藏的指数时留在当前页，搜索则按标的类型跳转。
    const group = groups.findIndex(item => item.codes.includes(s.code))
    if (target !== '自选股' && group >= 0) {
      selections.value[group] = s.code
      activeGroup.value = group
      switchTab('行情')
    } else {
      if (s.name && s.name !== s.code) names[s.code] = s.name
      watchCode.value = s.code
      switchTab('自选股')
    }
  }

  let lastHistory = 0
  // 盘中报价按 30 秒轮询；K 线与服务端 5 分钟缓存同步，手动刷新不受交易时段限制。
  function refresh(manual = true) {
    if (preview || document.hidden) return
    if (manual && tab.value === '自选股') syncWatch()
    if (!controllers.has('overview')) loadOverview(true)
    if (!controllers.has('constituents')) loadIndexBoard()
    if (!controllers.has('sectors')) loadSectors()
    if (!controllers.has('quotes')) loadQuotes(true)
    if (manual && !controllers.has('industries')) loadIndustries()
    if ((manual || Date.now() - lastHistory >= HISTORY_TTL) && !controllers.has('valuation')) loadValuation()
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
    // 资讯和 AI洞察都不依赖行情轮询，返回行情页时再核对交易时段。
    const usesQuotes = (name: string) => name === '行情' || name === '自选股'
    function resume() {
      if (document.hidden || !usesQuotes(tab.value)) polling.pause()
      else {
        syncWatch()
        polling.schedule(true)
      }
    }
    watch(tab, (next, previous) => {
      if (!usesQuotes(next)) polling.pause()
      else if (!document.hidden) {
        if (next === '自选股') syncWatch()
        if (!usesQuotes(previous)) {
          loadOverview(true)
          polling.schedule()
        }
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
              return { code: s.thscode, name: names[s.thscode]! }
            })
          }),
        300,
      )
      cleanup(() => clearTimeout(delay))
    })
    watch(stockCodes, () => loadQuotes(), { immediate: true })
    watch(industryCodes, loadIndustries)
    watch(selectedCode, (code, _, cleanup) => {
      controllers.get('valuation')?.abort()
      valuation.value = null
      if (!code || isIndex(code)) return
      const delay = setTimeout(loadValuation, 300)
      cleanup(() => clearTimeout(delay))
    })
    watch(trendCodes, (codes) => {
      clearTimeout(trendTimer)
      if (!codes) loadTrends()
      else trendTimer = setTimeout(loadTrends, 140)
    })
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
      // 优先加载指数概览与主图，避免冷启动时同时争用上游的两个请求名额。
      if (usesQuotes(tab.value)) {
        loadOverview().then(() => {
          if (mounted && !controllers.has('sectors') && !sectors.value) loadSectors()
        })
        if (!document.hidden) polling.schedule()
      }
      document.addEventListener('visibilitychange', resume)
    })
    onUnmounted(() => {
      mounted = false
      observer?.disconnect()
      clearTimeout(trendTimer)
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
    insight,
    channel,
    switchTab,
    ...watchlist,
    rememberName,
    addToWatchlist,
    vTrendRow,
    selected,
    valuation,
    period,
    adjust,
    panel,
    query,
    status,
    list,
    matches,
    overview,
    indexBoard,
    loadIndexBoard,
    groups,
    activeGroup,
    chartRows,
    chartStale,
    select,
    refresh,
    loadHistory,
  }
}
