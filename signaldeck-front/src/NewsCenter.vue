<script setup lang="ts">
import type { Instrument, NewsDetail } from './types/market'
import type { Headline, Amount, NewsChannel, StockId } from './types/ui'
import { computed, onUnmounted, ref, watch } from 'vue'
import {
  Activity, AlignLeft, ArrowUpRight, CalendarDays, ChevronDown, ChevronRight,
  FileText, Flame, Layers, List, Newspaper, Radio, RefreshCw, Search, Star, X,
} from 'lucide-vue-next'
import { marketApi } from './api'
import { isIndex } from './quotes'
import { newsAge, newsDay, newsLink, newsTime, plainNews } from './news'
import { useNews } from './useNews'
import { openWatchUpdates } from './useWatchlist'
import TopicCover from './TopicCover.vue'

const props = defineProps<{ preview: boolean; stocks: StockId[]; syncing: boolean; watchError: string }>()
const emit = defineEmits<{ expired: []; sync: []; manage: []; 'stock-name': [code: string, name: string] }>()
const expire = () => emit('expired')
const labels = { flash: '7×24 快讯', watch: '自选资讯', moves: '市场异动', notices: '公司公告', topics: '热点专题' }
const icons = { flash: Radio, watch: Star, moves: Activity, notices: FileText, topics: Layers }
const compact = ref(false)
// 相对时间只更新本地时钟，不增加资讯请求。
const now = ref(Date.now())
const tick = setInterval(() => { now.value = Date.now() }, 30000)
const fullTime = (ms: Amount) => ms ? newsDay(ms!) + ' ' + newsTime(ms) : ''
const dateFormat = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', month: 'long', day: 'numeric', weekday: 'short',
})
function dayLabel(ms: number | null) {
  const day = newsDay(ms!)
  const today = newsDay(now.value)
  if (day.slice(0, 4) !== today.slice(0, 4)) return day
  return (day === today ? '今天 · ' : '') + dateFormat.format(ms!).replace('周', ' 周')
}
const channel = defineModel<NewsChannel>('channel', { required: true })
const members = computed(() => props.stocks.filter(s => s.industry !== '指数' && !isIndex(s.code)))
const { changeChannel, date, stock, selected, partial, visible, more, truncated, filterable,
  sideChannel, sidebar, updated, busy, error, load, loadMore } = useNews(props.preview, expire, channel, members)
const query = ref('')
const results = ref<Instrument[]>([])
const hint = ref('')
const dialog = ref<HTMLDialogElement>()
const reading = ref<(Headline & { type: NewsChannel }) | null>(null)
const detail = ref<NewsDetail | null>(null)
const detailState = ref('')
const original = computed(() => newsLink(reading.value?.url))
// 全市场公告来自快讯流，选定个股后使用正式公告。两种来源的时间精度和详情接口都不同。
const byStock = computed(() => channel.value === 'notices' && !!stock.value)
const dated = computed(() => channel.value === 'topics' || byStock.value)
let detailRequest: AbortController | undefined

function refresh() {
  if (channel.value === 'watch') emit('sync')
  load(channel.value === 'flash' || channel.value === 'watch' ? 'update' : 'reset')
}

// 自选版本核对独立于资讯刷新。只在自选资讯前台运行，复用父组件的账号校验与写入锁。
watch(channel, (value, _, cleanup) => {
  if (value !== 'watch' || props.preview) return
  let timer: number
  function sync() {
    clearTimeout(timer)
    if (document.hidden) return
    emit('sync')
    timer = setTimeout(sync, 30000)
  }
  sync()
  const updates = openWatchUpdates()
  if (updates) updates.onmessage = event => {
    if (event.data === 'changed') sync()
  }
  document.addEventListener('visibilitychange', sync)
  cleanup(() => {
    updates?.close()
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', sync)
  })
}, { immediate: true })

// 排序、置顶及名称补齐不改变成员。移除正在阅读的标的时，不保留其旧详情。
const memberKey = computed(() => channel.value === 'watch'
  ? members.value.map(s => s.code).sort().join(',') : '')
watch(memberKey, async (key, _, cleanup) => {
  const related = reading.value?.related
  if (related && !related.some(s => members.value.some(m => m.code === s.code))) {
    detailRequest?.abort()
    dialog.value?.close()
    reading.value = null
  }
  if (!key || props.preview) return
  const codes = members.value.filter(s => !s.name || s.name === s.code).map(s => s.code)
  if (!codes.length) return
  const request = new AbortController()
  cleanup(() => request.abort())
  try {
    const data = await marketApi('quotes', { codes: codes.join(',') }, request.signal)
    if (!request.signal.aborted) {
      for (const item of data.items) {
        if (item.name && item.name !== item.thscode) emit('stock-name', item.thscode, item.name)
      }
    }
  } catch (e) {
    if (!request.signal.aborted && (e as Error).message === 'expired') expire()
    // 名称缺失时仍可按代码匹配或选中单股。
  }
}, { immediate: true })

function choose(item: Instrument | null) {
  stock.value = item
  query.value = ''
}
watch(channel, () => { query.value = '' })
// 关键词变化时既要清除防抖计时器，也要取消已发出的搜索，避免旧结果覆盖新输入。
watch(query, (value, _, cleanup) => {
  const q = value.trim()
  results.value = []
  hint.value = ''
  if (!q || props.preview) return
  const request = new AbortController()
  hint.value = '搜索中…'
  const delay = setTimeout(async () => {
    try {
      const found = await marketApi('search', { q, limit: 8 }, request.signal)
      if (request.signal.aborted) return
      results.value = found.filter((s) => !isIndex(s.thscode))
      hint.value = results.value.length ? '' : '未找到匹配的 A 股'
    } catch (e) {
      if (request.signal.aborted) return
      if ((e as Error).message === 'expired') return expire()
      hint.value = '搜索暂不可用，请稍后重试'
    }
  }, 300)
  cleanup(() => { clearTimeout(delay); request.abort() })
})

function stamp(item: Headline, type: NewsChannel) {
  if (!item.time) return '—'
  if (type === 'topics') return newsAge(item.time, now.value)
  if (item.official) return '公告日'
  if (type === 'notices' && byStock.value) return newsDay(item.time)
  return newsTime(item.time)
}
function excerpt(item: Headline) {
  if (!item.summary || item.summary.trim() === item.title.trim()) return ''
  return item.summary.replaceAll('->', ' → ')
}
// 先用列表摘要打开弹窗。侧栏与主栏可能来自不同频道，详情类型以被点击的条目为准。
async function read(item: Headline, type: NewsChannel) {
  detailRequest?.abort()
  reading.value = { ...item, type }
  detail.value = null
  detailState.value = ''
  if (!dialog.value) return
  dialog.value.showModal()
  dialog.value.scrollTop = 0
  if (props.preview || !item.detailId) return
  const request = new AbortController()
  detailRequest = request
  detailState.value = 'loading'
  try {
    const kind = item.official || (type === 'notices' && byStock.value) ? 'notice' : 'article'
    const result = await marketApi('news/detail', { kind, id: item.detailId }, request.signal)
    if (request.signal.aborted) return
    // 公告解读可能包含 HTML，只把提取后的文本交给模板渲染。
    detail.value = { ...result, content: plainNews(result.content) }
    detailState.value = ''
  } catch (e) {
    if (request.signal.aborted) return
    if ((e as Error).message === 'expired') return expire()
    detailState.value = 'error'
  }
}
onUnmounted(() => {
  clearInterval(tick)
  detailRequest?.abort()
})
</script>

<template>
  <main class="wrap news" @click="query = ''">
    <div class="summary">
      <h2>资讯中心<small>{{ preview ? '模拟资讯' : '同花顺' }}<time v-if="!preview && updated"
        :title="fullTime(updated)"> · {{ newsAge(updated, now) }}更新</time></small></h2>
      <div class="summary-actions">
        <div class="periods density" role="group" aria-label="显示方式">
          <button :class="{ active: !compact }" :aria-pressed="!compact" aria-label="显示摘要" title="显示摘要" @click="compact = false">
            <AlignLeft :size="16" /><span>摘要</span>
          </button>
          <button :class="{ active: compact }" :aria-pressed="compact" aria-label="只看标题" title="只看标题" @click="compact = true">
            <List :size="16" /><span>标题</span>
          </button>
        </div>
        <button v-if="!preview" :disabled="busy" @click="refresh">
          <RefreshCw :size="16" :class="{ rotating: busy }" /> 刷新
        </button>
      </div>
    </div>
    <div class="news-layout">
      <section class="feed" :aria-label="labels[channel]" :aria-busy="busy">
        <div class="channels" role="group" aria-label="资讯栏目">
          <button v-for="(name, key) in labels" :key="key" :aria-pressed="channel === key"
            @click="changeChannel(key)"><component :is="icons[key]" :size="17" />{{ name }}</button>
        </div>
        <div v-if="channel === 'watch'" class="filters watch-filters">
          <select v-model="selected" aria-label="筛选自选股" :disabled="!members.length">
            <option value="">全部自选 · {{ members.length }} 只</option>
            <option v-for="s in members" :key="s.code" :value="s.code">
              {{ s.name === s.code ? s.code : s.name + '  ' + s.code }}
            </option>
          </select>
          <span>{{ selected ? '相关快讯、当日异动和正式公告' : '按名称和代码匹配，选择单股可看正式公告' }}</span>
          <button @click.stop="emit('manage')">管理自选</button>
        </div>
        <p v-if="channel === 'watch' && watchError" class="message warning" role="alert">
          {{ watchError }} <button :disabled="syncing" @click="emit('sync')">重试</button>
        </p>
        <div v-if="filterable && !preview" class="filters">
          <input v-if="channel === 'moves'" type="date" :value="date" :max="newsDay()" aria-label="异动日期"
            @change="date = ($event.target as HTMLInputElement).value || newsDay()" />
          <span v-else>{{ stock ? '个股公告' : '全市场公告快讯' }}</span>
          <button v-if="stock" class="chosen" @click="choose(null)">{{ stock.name || stock.thscode }} <X :size="15"/> </button>
          <div v-else class="company" @click.stop>
            <Search :size="16" />
            <input v-model="query" maxlength="40" aria-label="按股票筛选" placeholder="股票名称 / 代码"
              @keydown.esc="query = ''" @keydown.enter="results.length && choose(results[0]!)" />
            <div v-if="query.trim()" class="matches">
              <p v-if="hint">{{ hint }}</p>
              <button v-for="s in results" :key="s.thscode" @click="choose(s)">{{ s.name }} <small>{{ s.thscode }}</small></button>
            </div>
          </div>
        </div>
        <p v-if="truncated" class="message">当前结果仅包含部分异动，可按个股筛选查看更多。</p>
        <p v-if="error" role="status" class="message warning">{{ partial ? '部分资讯未能更新。' : '资讯暂时无法更新。' }}<button @click="load(error)">重试</button></p>
        <div v-if="channel === 'watch' && !members.length" class="blank" role="status">
          <Star :size="32" :stroke-width="1.5" />
          {{ syncing ? '正在同步自选股…' : watchError ? '暂未获取自选股' : props.stocks.length ? '自选资讯仅支持 A 股，请添加股票' : '还没有自选股，添加后即可查看相关资讯' }}
        </div>
        <div v-else-if="!visible.length && busy" class="loading" role="status" aria-label="正在加载资讯">
          <div v-for="n in 5" :key="n"></div>
        </div>
        <div v-else-if="!visible.length && !error" class="blank" role="status">
          <Newspaper :size="32" :stroke-width="1.5" />
          {{ channel === 'moves' ? '当天暂无 A 股异动，可选择其他日期' : channel === 'watch' && more ? '已加载的资讯中暂无匹配，可加载更多或选择单只股票' : '暂无相关资讯' }}
        </div>
        <div v-else class="articles" :class="{ dated, compact, topics: channel === 'topics' }">
          <template v-for="(item, i) in visible" :key="item.id">
            <div v-if="item.time && !dated &&
              (!i || newsDay(item.time) !== newsDay(visible[i - 1]!.time))" class="day">
              <CalendarDays :size="15" />{{ dayLabel(item.time) }}
            </div>
            <button v-if="channel === 'topics' && !compact && i === 0" class="feature"
              aria-haspopup="dialog" @click="read(item, channel)">
              <TopicCover :item="item" :now="now" featured />
            </button>
            <button v-else class="story" aria-haspopup="dialog" @click="read(item, channel)">
              <time v-if="channel !== 'topics'">{{ stamp(item, channel) }}</time>
              <span class="story-text">
                <span v-if="item.related" class="related">
                  <span v-for="s in item.related.slice(0, 3)" :key="s.code" :title="s.code">{{ s.name }}</span>
                  <span v-if="item.related.length > 3">等 {{ item.related.length }} 只</span>
                </span>
                <strong><em v-if="channel !== 'topics' && (item.label || item.important)">{{ item.label || '重点' }}</em>{{ item.title }}</strong>
                <span v-if="!compact && excerpt(item)" class="excerpt">{{ excerpt(item) }}</span>
                <span v-if="channel === 'topics'" class="topic-meta">
                  <em v-if="item.label || item.important">{{ item.label || '重点' }}</em>
                  <time :title="fullTime(item.time)">{{ stamp(item, channel) }}</time>
                </span>
              </span>
              <TopicCover v-if="channel === 'topics' && !compact" :item="item" />
              <ChevronRight v-else :size="16" />
            </button>
          </template>
        </div>
        <button v-if="more && !error" class="more" :disabled="busy" @click="loadMore">
          {{ busy ? '加载中…' : '加载更多' }} <ChevronDown :size="16" />
        </button>
      </section>
      <section class="side" :class="{ wire: sideChannel === 'flash' }" :aria-label="labels[sideChannel] + '精选'">
        <div class="side-head">
          <h3><Flame v-if="sideChannel === 'topics'" :size="19"/><Radio v-else :size="18"/>{{ labels[sideChannel] }}</h3>
          <button @click="changeChannel(sideChannel)">全部 <ChevronRight :size="14" /></button>
        </div>
        <button v-for="(item, i) in sidebar" :key="item.id" class="side-story"
          :class="{ feature: i === 0 && sideChannel === 'topics', illustrated: i > 0 && sideChannel === 'topics' }"
          aria-haspopup="dialog" @click="read(item, sideChannel)">
          <TopicCover v-if="i === 0 && sideChannel === 'topics'" :item="item" :now="now" featured />
          <template v-else>
            <span>
              <time v-if="sideChannel === 'flash'" :title="fullTime(item.time)">{{ newsDay(item.time) === newsDay(now) ? newsTime(item.time) : newsDay(item.time) }}</time>
              <strong>{{ item.title }}</strong>
              <span v-if="sideChannel === 'topics'" class="topic-meta">
                <em v-if="item.label || item.important">{{ item.label || '重点' }}</em>
                <time :title="fullTime(item.time)">{{ stamp(item, sideChannel) }}</time>
              </span>
            </span>
            <TopicCover v-if="sideChannel === 'topics'" :item="item" />
          </template>
        </button>
        <p v-if="!sidebar.length" class="message">暂无内容</p>
      </section>
    </div>
    <dialog ref="dialog" aria-labelledby="story-title" @click.self="dialog?.close()" @close="detailRequest?.abort()">
      <div v-if="reading" class="reader">
        <div class="reader-head">
          <span><component :is="icons[reading.type]" :size="17" /> {{ labels[reading.type] }}</span>
          <button aria-label="关闭资讯详情" autofocus @click="dialog?.close()"><X :size="21" /></button>
        </div>
        <h2 id="story-title">{{ detail?.title || reading.title }}</h2>
        <small>{{ preview ? '模拟资讯' : detail?.source || '同花顺' }}
          <template v-if="reading.time">&#x3000;{{ newsDay(reading.time) }} {{ reading.official || (reading.type === 'notices' && byStock) ? '' : newsTime(reading.time) }}</template>
        </small>
        <p class="body">{{ detail?.content || excerpt(reading) || (detailState === 'loading' ? '正在加载…' : original ? '暂无摘要，请查看原文。' : reading.summary || '暂无更多内容') }}</p>
        <p v-if="detailState === 'error'" class="message">详情暂不可用。<button @click="read(reading, reading.type)">重试</button></p>
        <div v-if="original" class="source"><a :href="original" target="_blank" rel="noopener noreferrer">查看原文 <ArrowUpRight :size="16" /></a></div>
      </div>
    </dialog>
  </main>
</template>

<style scoped>
.news {
  --inset: clamp(18px, 2vw, 26px);
  --head-h: 60px;
  --line: color-mix(in srgb, var(--border) 74%, var(--surface));
}
.news .summary { min-height: 34px }
.news .summary-actions { gap: 18px }
.density button, .channels button, .day, .side-head, .side-head h3, .side-head button,
.filters, .chosen, .company, .more, .reader-head, .reader-head span,
.source a, .blank {
  display: flex;
  align-items: center;
  gap: 7px;
}
.density button { font-size: 13px; padding: 6px 12px; color: var(--muted) }
.density button:hover, .density button.active { color: var(--blue); text-decoration: none }
.news-layout {
  display: grid;
  grid-template-columns: minmax(0, 2.15fr) minmax(298px, 1fr);
  gap: 18px;
  align-items: start;
}
.channels, .side-head {
  display: flex;
  align-items: stretch;
  gap: clamp(24px, 2.7vw, 44px);
  height: var(--head-h);
  padding-inline: var(--inset);
  border-bottom: 1px solid var(--border);
}
.channels button {
  position: relative;
  color: var(--muted);
  font-size: 15px;
  white-space: nowrap;
}
.channels button:hover, .channels [aria-pressed=true], .side-head button:hover,
.story:is(:hover, :focus-visible) strong, .message button, .more, .reader-head { color: var(--blue) }
.channels [aria-pressed=true] { font-weight: 600 }
.channels [aria-pressed=true]::after {
  content: '';
  position: absolute;
  inset: auto 0 -1px;
  height: 3px;
  border-radius: 3px 3px 0 0;
  background: currentColor;
}
.filters, .message, .side-head button, .blank { color: var(--muted); font-size: 13px }
.filters {
  justify-content: space-between;
  padding: 12px var(--inset);
  background: color-mix(in srgb, var(--paper) 56%, var(--surface));
  border-bottom: 1px solid var(--line);
  flex-wrap: wrap;
}
.company, .filters input[type=date], .chosen, .watch-filters select {
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface);
  padding: 0 10px;
  color: var(--ink);
  height: 34px;
  box-sizing: border-box;
}
.company { position: relative; max-width: 100%; color: var(--muted) }
.company input { width: 164px; min-width: 0; color: var(--ink); outline: 0 }
.company:focus-within { border-color: var(--blue) }
.chosen { color: var(--blue); background: var(--soft) }
.watch-filters { gap: 12px }
.watch-filters select { max-width: 65%; cursor: pointer; font: inherit }
.watch-filters span { margin-right: auto }
.watch-filters button { color: var(--blue); font-weight: 500 }
.related { display: flex; flex-wrap: wrap; gap: 4px 12px; margin-bottom: 4px; color: var(--blue); font-size: 13px; font-weight: 600 }
.matches {
  position: absolute;
  right: 0;
  top: calc(100% + 6px);
  width: min(265px, 80vw);
  padding: 6px;
  background: var(--surface);
  border: 1px solid var(--border);
  box-shadow: 0 10px 32px #0b183525;
  z-index: 2;
  border-radius: 9px;
}
.matches p, .matches button { padding: 10px }
.matches button { width: 100%; display: flex; justify-content: space-between; gap: 10px; color: var(--ink) }
.matches button:hover { background: var(--soft); color: var(--blue) }

/* 时间、节点和标题共用首行中心线。多行摘要与紧凑模式都不会改变节点的位置。 */
.articles { --rail: 78px; --pad-y: 18px; padding-block: 0 10px }
.articles.dated { --rail: 98px; padding-top: 5px }
.articles.compact { --pad-y: 13px }
.day {
  padding: 20px var(--inset) 3px;
  color: var(--muted);
  font-size: 13px;
  font-weight: 500;
  line-height: 20px;
}
.day::after { content: ''; flex: 1; height: 1px; background: var(--line); margin-left: 7px }
.story {
  --axis: calc(var(--inset) + var(--rail));
  --center: calc(var(--pad-y) + 13px);
  display: grid;
  grid-template-columns: var(--rail) minmax(0, 1fr) 16px;
  gap: 21px;
  align-items: start;
  width: 100%;
  padding: var(--pad-y) var(--inset);
  text-align: left;
  position: relative;
  line-height: 26px;
  outline-offset: -3px;
}
.story time, .side-story time {
  font-size: 13px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.story::before, .story::after {
  content: '';
  position: absolute;
  left: var(--axis);
  transform: translateX(-50%);
}
.story::before { inset-block: 0; width: 1px; background: var(--border) }
.story::after {
  top: calc(var(--center) - 3.5px);
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: color-mix(in srgb, var(--muted) 45%, var(--surface));
  box-shadow: 0 0 0 4px var(--surface);
}
.story:first-child::before, .day + .story::before { top: var(--center) }
.story:last-child::before, .story:has(+ .day)::before { bottom: calc(100% - var(--center)) }
.day:first-child + .story time { color: var(--blue); font-weight: 600 }
.day:first-child + .story::after, .story:is(:hover, :focus-visible)::after {
  background: var(--blue);
  box-shadow: 0 0 0 5px color-mix(in srgb, var(--blue) 12%, var(--surface));
}
.story:is(:hover, :focus-visible) { background: color-mix(in srgb, var(--soft) 52%, var(--surface)) }
.story-text { position: relative; overflow-wrap: anywhere }
.story + .story .story-text::before {
  content: '';
  position: absolute;
  top: calc(-1 * var(--pad-y));
  left: 0;
  right: -37px;
  height: 1px;
  background: var(--line);
}
.story strong { display: block; font-size: 16px; font-weight: 600; text-wrap: balance }
.compact .story strong { font-size: 15px; font-weight: 500 }
.story em, .topic-meta em {
  display: inline-block;
  font: 500 12px/20px Arial, 'Microsoft YaHei', sans-serif;
  color: var(--blue);
  background: var(--soft);
  padding-inline: 6px;
  margin: 0 8px 0 0;
  border-radius: 4px;
  vertical-align: 1px;
}
.story svg { margin-top: 5px; opacity: 0; transition: opacity .15s }
.story:is(:hover, :focus-visible) svg { opacity: 1 }
.excerpt {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-top: 5px;
  font-size: 14px;
  color: var(--muted);
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.more { justify-content: center; width: 100%; font-size: 14px; padding: 16px; border-top: 1px solid var(--border) }
.more:hover { background: var(--soft); border-radius: 0 0 14px 14px }

/* 专题首图与缩略图预留尺寸，图片加载不影响列表位置。 */
.side {
  --inset: clamp(16px, 1.65vw, 24px);
  position: sticky;
  top: 18px;
  max-height: calc(100dvh - 36px);
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: var(--border) transparent;
  scroll-padding-top: var(--head-h);
  padding-bottom: 5px;
}
.side-head {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--surface);
  justify-content: space-between;
  align-items: center;
}
.side-head h3 { font-size: 17px }
.side-head h3 svg { color: var(--blue) }
.side-head button { gap: 2px }
.side-story, .feature {
  display: block;
  width: calc(100% - 2 * var(--inset));
  margin-inline: var(--inset);
  padding-block: 16px;
  text-align: left;
  line-height: 1.55;
  overflow-wrap: anywhere;
}
.side-story strong { display: block; font-size: 15px; font-weight: 600; text-wrap: pretty }
.side-story + .side-story { border-top: 1px solid var(--line) }
.side-story:hover strong { color: var(--blue) }
.feature { margin-block: var(--inset) 2px; padding: 0; border-radius: 11px }
.feature + .side-story { border: 0 }
.side-story.illustrated {
  display: grid;
  grid-template-columns: minmax(0,1fr) 28%;
  gap: 12px;
  align-items: center;
}
.side-story.illustrated strong {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.side-story .cover:not(.featured) { aspect-ratio: 1.46; width: 100% }
.articles.topics { padding-top: 0 }
.topics .feature { margin-bottom: 5px }
.topics .story { grid-template-columns: minmax(0,1fr) 23%; align-items: center }
.topics .story-text { grid-column: 1 }
.topics .story .cover { aspect-ratio: 16 / 9; width: 100% }
.topics .story strong { font-size: 17px; line-height: 1.55; line-break: strict }
.topics .story .excerpt { margin-top: 6px; text-wrap: pretty }
.topic-meta { display: flex; align-items: center; margin-top: 10px; line-height: 20px }
.topic-meta time { font-size: 12px }
.topic-meta em { max-width: 58%; white-space: nowrap; text-overflow: ellipsis; overflow: hidden }
.topics.compact .story { grid-template-columns: minmax(0,1fr) 16px }
.topics.compact .story strong { font-size: 15px }
.topics.compact .topic-meta, .side .topic-meta { margin-top: 5px }
.topics .story::before, .topics .story::after, .topics .story-text::before { display: none }
.topics .story + .story { border-top: 1px solid var(--line) }

/* 侧栏快讯沿用主时间线，保留精确的盘中时间。 */
.wire .side-story { position: relative; padding: 13px 0 13px 19px; border: 0 }
.wire .side-story::before, .wire .side-story::after {
  content: '';
  position: absolute;
  background: var(--border);
}
.wire .side-story::before { top: 0; bottom: 0; left: 4px; width: 1px }
.wire .side-story::after {
  top: 21px;
  left: 1px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  box-shadow: 0 0 0 4px var(--surface);
}
.wire .side-story:first-of-type::before { top: 24px }
.wire .side-story:last-of-type::before { bottom: calc(100% - 24px) }
.wire .side-story:first-of-type::after, .wire .side-story:hover::after { background: var(--blue) }
.wire .side-story:first-of-type time { color: var(--blue) }
.wire .side-story strong {
  margin-top: 4px;
  font-size: 14px;
  font-weight: 500;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  overflow: hidden;
}

.message { padding: 16px var(--inset) }
.warning { color: var(--warning) }
.blank { flex-direction: column; justify-content: center; min-height: 280px; gap: 14px; padding-inline: var(--inset); text-align: center }
.loading { padding: 18px var(--inset) }
.loading div {
  height: 84px;
  background:
    linear-gradient(var(--line) 0 0) 0 20px / 9% 12px,
    linear-gradient(var(--line) 0 0) 17% 19px / 56% 15px,
    linear-gradient(var(--line) 0 0) 33% 48px / 78% 10px;
  background-repeat: no-repeat;
}
dialog {
  --gutter: clamp(22px, 3.5vw, 38px);
  background: var(--surface);
  color: var(--ink);
  border: 1px solid var(--border);
  border-radius: 16px;
  width: min(680px, 92vw);
  max-height: 84dvh;
  padding: 0;
  box-shadow: 0 20px 80px #04153840;
  overscroll-behavior: contain;
}
dialog::backdrop { background: #09132580; backdrop-filter: blur(3px) }
.reader { padding: 0 var(--gutter) 28px; overflow-wrap: anywhere }
.reader-head {
  position: sticky;
  top: 0;
  background: var(--surface);
  justify-content: space-between;
  margin-inline: calc(-1 * var(--gutter));
  padding: 12px var(--gutter);
  font-size: 14px;
  font-weight: 600;
  border-bottom: 1px solid var(--line);
}
.reader-head button { padding: 6px; border-radius: 7px; color: var(--muted) }
.reader-head button:hover { background: var(--soft); color: var(--blue) }
.reader h2 { display: block; font-size: 23px; line-height: 1.5; margin: 24px 0 10px; text-wrap: balance }
.reader small { line-height: 1.7 }
.body { margin-top: 22px; white-space: pre-line; line-height: 1.95; font-size: 16px }
.reader .message { padding: 12px 0 0 }
.source { border-top: 1px solid var(--border); padding-top: 18px; margin-top: 24px }
.source a { width: fit-content; font-weight: 500; font-size: 14px }
@media (prefers-reduced-motion: no-preference) {
  .rotating { animation: turn 1s linear infinite }
  dialog[open] { animation: reveal .18s ease-out }
  @keyframes turn { to { transform: rotate(360deg) } }
  @keyframes reveal { from { opacity: 0; transform: translateY(6px) } }
}
@media (max-width: 1140px) {
  .watch-filters span { order: 1; flex-basis: 100% }
  .channels { gap: 16px }
}
@media (max-width: 1020px) {
  .channels { gap: 20px }
  .channels button { font-size: 14px; gap: 5px }
  .articles { --rail: 70px }
  .story { column-gap: 15px }
  .story + .story .story-text::before { right: -31px }
}
@media (max-width: 900px) {
  .news-layout { grid-template-columns: minmax(0,1fr) }
  .side { display: none }
  .channels { gap: clamp(20px, 4vw, 40px) }
}
@media (max-width: 680px) {
  .news { --inset: 16px; --head-h: 50px }
  .news .summary { margin-bottom: 14px }
  .news .summary-actions { gap: 10px }
  .density button { padding: 7px 9px }
  .density span { display: none }
  .channels { justify-content: space-between; gap: 4px; padding-inline: 13px }
  .channels button { font-size: clamp(12px, 3.5vw, 15px) }
  .channels svg, .story svg { display: none }
  .filters { font-size: 12px; padding: 10px 12px }
  .filters input[type=date] { width: 120px; padding-inline: 5px }
  .company { padding-inline: 7px; gap: 4px; margin-left: auto }
  .company input { width: min(29vw, 144px) }
  .day { padding-top: 16px; font-size: 12px }
  .articles, .articles.dated { --rail: 4px; --pad-y: 14px }
  .articles.compact { --pad-y: 11px }
  .story {
    --center: calc(var(--pad-y) + 9px);
    grid-template-columns: var(--rail) minmax(0,1fr);
    gap: 4px 14px;
    line-height: 1.6;
  }
  .story time, .story-text { grid-column: 2 }
  .topics .story { grid-template-columns: minmax(0,1fr) 29%; gap: 12px }
  .topics .story strong { font-size: 15px }
  .topics .story .cover { aspect-ratio: 1.4 }
  .topics .story .excerpt { -webkit-line-clamp: 1 }
  .topics.compact .story { grid-template-columns: minmax(0,1fr) }
  .topic-meta { margin-top: 6px; flex-wrap: wrap; row-gap: 4px }
  .story time { font-size: 12px; line-height: 18px }
  .story + .story .story-text::before { top: calc(-1 * var(--pad-y) - 22px); right: 0 }
  .story strong { font-size: 15px }
  .excerpt { font-size: 13px }
  .reader h2 { font-size: 20px }
  .body { font-size: 15px }
}
@media (max-width: 365px) {
  .channels { padding-inline: 6px; gap: 2px }
  .channels button { font-size: 11px }
  .news .summary-actions { gap: 6px }
  .density button { padding-inline: 7px }
  .news .summary h2 { font-size: 17px }
  .news .summary small { font-size: 10px }
}
</style>
