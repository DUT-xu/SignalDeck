import { computed, onUnmounted, ref, watch } from 'vue'
import { marketApi } from './api'
import { mergeNews, newsDay, newsDelay, previewNews } from './news'

export function useNews(preview, expire) {
  const channel = ref('flash')
  const date = ref(newsDay())
  const stock = ref(null)
  const items = ref([])
  const sidebar = ref([])
  const updated = ref(null)
  const busy = ref(false)
  const error = ref('')
  const truncated = ref(false)
  const cursor = ref('')
  const count = ref(20)
  const visible = computed(() => items.value.slice(0, count.value))
  const more = computed(() => count.value < items.value.length || !!cursor.value)
  const sideChannel = computed(() => channel.value === 'topics' ? 'flash' : 'topics')
  const filterable = computed(() => ['moves', 'notices'].includes(channel.value))
  const params = computed(() => ({
    channel: channel.value,
    ...(channel.value === 'moves' ? { date: date.value } : {}),
    ...(filterable.value && stock.value ? { code: stock.value.thscode } : {}),
  }))
  let timer, current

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
    const query = { ...params.value }
    const first = items.value[0]
    const update = mode === 'update' && first?.seq && first.time
    const append = mode === 'more'
    if (update) Object.assign(query, { cursor: first.seq, since: first.time })
    if (append) query.cursor = cursor.value
    busy.value = true
    error.value = ''
    try {
      const data = preview ? { items: previewNews(channel.value, query.date) }
        : await marketApi('news', query, request.signal)
      if (request.signal.aborted) return
      if (!Array.isArray(data.items)) throw new Error('invalid')
      const previous = update || append ? items.value : []
      items.value = mergeNews(previous, data.items, channel.value)
      if (!update) {
        cursor.value = data.nextCursor && data.nextCursor !== query.cursor ? data.nextCursor : ''
        truncated.value = !!data.truncated
        count.value = append ? count.value + 20 : 20
      }
      updated.value = Date.now()
    } catch (e) {
      if (request.signal.aborted) return
      if (e.message === 'expired') return expire()
      error.value = mode
    } finally {
      if (current === request) {
        current = null
        busy.value = false
        schedule()
      }
    }
  }

  function loadMore() {
    if (count.value < items.value.length) count.value += 20
    else if (cursor.value) load('more')
  }
  function changeChannel(value) {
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
      if (!request.signal.aborted && e.message === 'expired') expire()
    }
  }, { immediate: true })

  function visibility() {
    clearTimeout(timer)
    if (!document.hidden && !preview && channel.value === 'flash' && !busy.value) {
      if (Date.now() - updated.value >= 60000) load('update')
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
