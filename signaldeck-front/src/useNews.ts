import type { Instrument, MarketEndpoints, NewsPage } from './types/market'
import type { Headline, NewsChannel, StockId } from './types/ui'
import { computed, onUnmounted, ref, shallowRef, watch, type Ref } from 'vue'
import { marketApi } from './api'
import { mergeNews, newsDay, newsDelay, previewNews } from './news'
import { loadWatchNews, matchWatchNews, type WatchSources } from './watchNews'

export function useNews(preview: boolean, expire: () => void, channel: Ref<NewsChannel>, members: Ref<StockId[]>) {
  const date = ref(newsDay())
  const stock = ref<Pick<Instrument,"name"|"thscode"> | null>(null)
  const items = ref<Headline[]>([])
  const sidebar = ref<Headline[]>([])
  const updated = ref<number | null>(null)
  const busy = ref(false)
  const error = ref('')
  const truncated = ref(false)
  const cursor = ref('')
  const count = ref(20)
  const selected = ref('')
  const sources = shallowRef<WatchSources>({})
  const empty = computed(() => channel.value === 'watch' && !members.value.length)
  const partial = ref(false)
  const rows = computed(() => channel.value === 'watch'
    ? matchWatchNews(sources.value, members.value, selected.value) : items.value)
  const visible = computed(() => rows.value.slice(0, count.value))
  const more = computed(() => count.value < rows.value.length || !!cursor.value ||
    Object.values(sources.value).some(source => source.cursor))
  const live = computed(() => channel.value === 'flash' || (channel.value === 'watch' && !empty.value))
  watch(members, stocks => {
    if (selected.value && !stocks.some(s => s.code === selected.value)) selected.value = ''
  })
  const sideChannel = computed(() => channel.value === 'topics' ? 'flash' : 'topics')
  const filterable = computed(() => ['moves', 'notices'].includes(channel.value))
  // 只跟踪当前栏目支持的筛选项，避免将异动日期传给公告，或用上个栏目的股票限制快讯。
  const params = computed(() => ({
    channel: channel.value,
    ...(channel.value === 'watch' ? { code: selected.value } : {}),
    ...(channel.value === 'moves' ? { date: date.value } : {}),
    ...(filterable.value && stock.value ? { code: stock.value.thscode } : {}),
  }))
  let timer: number, current: AbortController | null | undefined

  function schedule() {
    clearTimeout(timer)
    if (!preview && !document.hidden && live.value)
      timer = setTimeout(() => load('update'), newsDelay(Date.now()))
  }

  // 翻页和增量刷新走不同游标。增量请求不能覆盖列表尾部的历史游标。
  async function load(mode = 'reset') {
    clearTimeout(timer)
    current?.abort()
    if (empty.value) {
      current = null
      busy.value = false
      return
    }
    const request = new AbortController()
    current = request
    const append = mode === 'more'
    busy.value = true
    error.value = ''
    try {
      if (channel.value === 'watch') {
        const result = await loadWatchNews(sources.value, mode, selected.value, preview, request.signal,
          marketApi, pages => { sources.value = pages })
        if (request.signal.aborted) return
        sources.value = result.sources
        truncated.value = !!result.sources.moves?.truncated
        partial.value = result.failed && result.succeeded
        if (result.failed) error.value = mode
        if (result.succeeded) {
          if (append) count.value += 20
          updated.value = Date.now()
        }
        return
      }
      const query: MarketEndpoints["news"]["params"] = { ...params.value, channel: channel.value }
      const first = items.value[0]
      // 增量刷新需要首条记录的序号和时间。首屏为空或缺少定位信息时重新获取首页。
      const update = mode === 'update' && first?.seq && first.time
      if (update) Object.assign(query, { cursor: first.seq, since: first.time })
      if (append) query.cursor = cursor.value
      const data: Partial<Omit<NewsPage,'items'>> & {items: Headline[]} = preview ? { items: previewNews(channel.value, query.date) }
        : await marketApi('news', query, request.signal)
      if (request.signal.aborted) return
      if (!Array.isArray(data.items)) throw new Error('invalid')
      const previous = update || append ? items.value : []
      items.value = mergeNews(previous, data.items, channel.value)
      if (!update) {
        // 上游重复返回当前游标时停止翻页，避免“加载更多”反复请求同一页。
        cursor.value = data.nextCursor && data.nextCursor !== query.cursor ? data.nextCursor : ''
        truncated.value = !!data.truncated
        count.value = append ? count.value + 20 : 20
      }
      // 这里记录列表成功刷新的本地时间，单条资讯的发布时间取 item.time。
      updated.value = Date.now()
    } catch (e) {
      if (request.signal.aborted) return
      if ((e as Error).message === 'expired') return expire()
      error.value = mode
    } finally {
      // 被取消的旧请求也会执行 finally，只有最新请求可以结束加载状态并安排下一次轮询。
      if (current === request) {
        current = null
        busy.value = false
        schedule()
      }
    }
  }

  // 增量刷新可能把旧消息挤出可见区，优先展开已有内容，读到列表末尾再向后端翻页。
  function loadMore() {
    if (count.value < rows.value.length) count.value += 20
    else if (more.value) load('more')
  }
  function changeChannel(value: NewsChannel) {
    if (value === channel.value) return
    stock.value = null
    selected.value = ''
    channel.value = value
    if (value === 'moves') date.value = newsDay()
  }
  watch([params, empty], () => {
    items.value = []
    sources.value = {}
    count.value = 20
    error.value = ''
    partial.value = false
    updated.value = null
    cursor.value = ''
    truncated.value = false
    load()
  }, { immediate: true })

  // 辅栏失败不影响主列表。仅在需要切换辅栏内容时查询。
  watch(sideChannel, async (channel, _, cleanup) => {
    const request = new AbortController()
    cleanup(() => request.abort())
    sidebar.value = []
    try {
      const rows = preview ? previewNews(channel)
        : (await marketApi('news', { channel }, request.signal)).items
      if (!request.signal.aborted) sidebar.value = rows.slice(0, channel === 'flash' ? 8 : 5)
    } catch (e) {
      if (!request.signal.aborted && (e as Error).message === 'expired') expire()
    }
  }, { immediate: true })

  function visibility() {
    clearTimeout(timer)
    if (!document.hidden && !preview && live.value && !busy.value) {
      if (Date.now() - updated.value! >= 60000) load('update')
      else schedule()
    }
  }
  document.addEventListener('visibilitychange', visibility)
  onUnmounted(() => {
    document.removeEventListener('visibilitychange', visibility)
    clearTimeout(timer)
    current?.abort()
    current = null
  })
  return { changeChannel, date, stock, selected, partial, visible, more, truncated, filterable,
    sideChannel, sidebar, updated, busy, error, load, loadMore }
}
