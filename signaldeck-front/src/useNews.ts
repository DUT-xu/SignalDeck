import type { Instrument, MarketEndpoints, Channel, NewsPage } from './types/market'
import type { Headline } from './types/ui'
import { computed, onUnmounted, ref, watch } from 'vue'
import { marketApi } from './api'
import { mergeNews, newsDay, newsDelay, previewNews } from './news'

export function useNews(preview: boolean, expire: () => void) {
  const channel = ref<Channel>('flash')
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
  const visible = computed(() => items.value.slice(0, count.value))
  const more = computed(() => count.value < items.value.length || !!cursor.value)
  const sideChannel = computed(() => channel.value === 'topics' ? 'flash' : 'topics')
  const filterable = computed(() => ['moves', 'notices'].includes(channel.value))
  // 只跟踪当前栏目支持的筛选项，避免将异动日期传给公告，或用上个栏目的股票限制快讯。
  const params = computed(() => ({
    channel: channel.value,
    ...(channel.value === 'moves' ? { date: date.value } : {}),
    ...(filterable.value && stock.value ? { code: stock.value.thscode } : {}),
  }))
  let timer: number, current: AbortController | null | undefined

  function schedule() {
    clearTimeout(timer)
    if (!preview && !document.hidden && channel.value === 'flash')
      timer = setTimeout(() => load('update'), newsDelay(Date.now()))
  }

  // 翻页和增量刷新走不同游标。增量请求不能覆盖列表尾部的历史游标。
  async function load(mode = 'reset') {
    clearTimeout(timer)
    current?.abort()
    const request = new AbortController()
    current = request
    const query: MarketEndpoints["news"]["params"] = { ...params.value }
    const first = items.value[0]
    // 增量刷新需要首条记录的序号和时间。首屏为空或缺少定位信息时重新获取首页。
    const update = mode === 'update' && first?.seq && first.time
    const append = mode === 'more'
    if (update) Object.assign(query, { cursor: first.seq, since: first.time })
    if (append) query.cursor = cursor.value
    busy.value = true
    error.value = ''
    try {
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
    if (count.value < items.value.length) count.value += 20
    else if (cursor.value) load('more')
  }
  function changeChannel(value: Channel) {
    if (value === channel.value) return
    stock.value = null
    channel.value = value
    if (value === 'moves') date.value = newsDay()
  }
  watch(params, () => {
    items.value = []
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
    if (!document.hidden && !preview && channel.value === 'flash' && !busy.value) {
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
  return { channel, changeChannel, date, stock, visible, more, truncated, filterable,
    sideChannel, sidebar, updated, busy, error, load, loadMore }
}
