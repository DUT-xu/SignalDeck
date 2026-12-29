<script setup lang="ts">
import type { StockId, AnalysisSettings } from './types/ui'
import type { AnalysisEvent, AnalysisEvents, TechnicalRequest } from './types/analysis'
import { computed, onUnmounted, ref, shallowRef, watch } from 'vue'
import {
  Search, ArrowRight, Square, FileChartColumn, Crosshair, ChevronLeft, ChevronRight,
  ChartCandlestick, Activity, ChartNoAxesColumn, X, LockKeyhole, Compass, Star, LoaderCircle,
} from 'lucide-vue-next'
import { marketApi } from './api'
import { resolveStockNames } from './stockNames'
import { isIndex, instruments } from './quotes'
import { readAnalysis } from './analysisStream'
import { useTypewriter } from './useTypewriter'
import SkipTyping from './SkipTyping.vue'
import AnalysisFacts from './AnalysisFacts.vue'
import AnalysisReport from './AnalysisReport.vue'
import AnalysisIllustration from './AnalysisIllustration.vue'

const props = defineProps<AnalysisSettings & { initialStock?: StockId | null }>()
const emit = defineEmits(['expired', 'retry-watch', 'stock-name'])
const presets: {id:TechnicalRequest["focus"]; label:string; title:string; topic:string; description:string}[] = [
  { id: 'overview', label: '综合研判', title: '多周期技术分析', topic: '不同周期的趋势是否一致？',
    description: '结合日、周、月线的均线、动能和成交量，说明支持与反对当前判断的证据，以及接下来要验证的信号。' },
  { id: 'volume', label: '量价关系', title: '量价关系分析', topic: '成交量能否支持当前走势？',
    description: '对比各周期的价格变化和前 5 期平均成交量，解释量价是否配合，以及突破或回落时要关注的变化。' },
  { id: 'levels', label: '关键区间', title: '支撑与压力区间', topic: '最近的支撑和压力在哪里？',
    description: '结合均线、布林带和近期高低点，说明关键价位的依据，以及如何用收盘价和成交量判断突破或失效。' },
  { id: 'risk', label: '风险观察', title: '技术风险观察', topic: '哪些风险值得优先关注？',
    description: '对比多周期趋势、动能与量价信号，区分已出现的风险和待确认的情景，说明哪些变化会加剧或缓解风险。' },
]
const query = ref('')
const results = ref<StockId[]>([])
const hint = ref('')
const selected = ref(props.initialStock ?? null)
const focus = ref(presets[0]!)
const unsupported = ref(false)
const startButton = ref<HTMLButtonElement>()
const facts = ref<AnalysisEvents["facts"] | null>(null)
const charts = shallowRef<AnalysisEvents["charts"] | null>(null)
const writer = useTypewriter(() => {
  status.value = '已完成'
  busy.value = false
  request = null
})
const { text: answer, canSkip } = writer
const busy = ref(false)
const status = ref('')
const error = ref('')
const choices = computed(() => props.stocks.filter(s => s.industry !== '指数' && !isIndex(s.code)))
const saved = computed(() => choices.value.some(stock => stock.code === selected.value?.code))
const adding = ref('')
const failedCode = ref('')
const pageSize = 9
const page = ref(1)
const pages = computed(() => Math.ceil(choices.value.length / pageSize))
const pageStocks = computed(() => choices.value.slice((page.value - 1) * pageSize, page.value * pageSize))
const selectedName = computed(() => {
  const stock = selected.value
  if (!stock || stock.name !== stock.code) return stock?.name
  return choices.value.find(s => s.code === stock.code)?.name || stock.code
})
// 只监听代码，名称逐条补齐时不打断同一页的其他请求。
const pageCodes = computed(() => pageStocks.value.map(s => s.code).join(','))
watch(pageCodes, async (_, previous, cleanup) => {
  if (props.preview) return
  const codes = pageStocks.value.filter(s => !s.name || s.name === s.code).map(s => s.code)
  if (!codes.length) return
  const ctrl = new AbortController()
  cleanup(() => ctrl.abort())
  try {
    await resolveStockNames(codes, ctrl.signal, (code, name) => emit('stock-name', code, name))
  } catch (error) {
    if (!ctrl.signal.aborted && (error as Error).message === 'expired') emit('expired')
  }
}, { immediate: true })
const industryNames = ref<Record<string,string>>({})
const loadingIndustries = ref(false)
const industryOf = (stock: StockId | null) => stock?.industry || industryNames.value[stock?.code ?? ''] || ''
const selectedIndustry = computed(() => industryOf(selected.value))

// 只补查当前页或搜索结果中缺少行业的股票。切换标的后丢弃过期请求。
const visibleCodes = computed(() => {
  const visible = !selected.value && query.value.trim() ? results.value : pageStocks.value
  return [...new Set([selected.value, ...visible].filter((s): s is StockId => !!s && !s.industry).map(s => s.code))].join(',')
})
watch(visibleCodes, async (value, _, cleanup) => {
  loadingIndustries.value = false
  if (props.preview || !value) return
  const codes = value.split(',').filter(code => !(code in industryNames.value)).join(',')
  if (!codes) return
  const ctrl = new AbortController()
  cleanup(() => ctrl.abort())
  loadingIndustries.value = true
  try {
    const data = await marketApi('industries', { codes }, ctrl.signal)
    if (ctrl.signal.aborted) return
    for (const [code, names] of Object.entries(data)) {
      if (Array.isArray(names)) industryNames.value[code] = names.join('、')
    }
  } catch (e) {
    if (!ctrl.signal.aborted && (e as Error).message === 'expired') emit('expired')
  } finally {
    if (!ctrl.signal.aborted) loadingIndustries.value = false
  }
}, { immediate: true })
watch(pages, count => { page.value = Math.max(1, Math.min(page.value, count)) })
const stockInput = ref<HTMLInputElement>()
let request: AbortController | null

watch(query, (text, _, cleanup) => {
  results.value = []
  hint.value = ''
  const q = text.trim()
  if (!q || selected.value) return
  const ctrl = new AbortController()
  hint.value = '搜索中…'
  const delay = setTimeout(async () => {
    try {
      const stocks = props.preview ? instruments.filter(s => (s.name + s.code).includes(q))
        : await marketApi('search', { q, limit: 12 }, ctrl.signal)
      if (ctrl.signal.aborted) return
      results.value = stocks.filter(s => !isIndex('thscode' in s ? s.thscode : s.code))
        .map(s => ({ code: 'thscode' in s ? s.thscode : s.code.slice(0, 6), name: s.name }))
      hint.value = results.value.length ? '' : '没有找到匹配的 A 股'
    } catch (e) {
      if (ctrl.signal.aborted) return
      if ((e as Error).message === 'expired') emit('expired')
      hint.value = '搜索暂不可用，请稍后重试'
    }
  }, 260)
  cleanup(() => { ctrl.abort(); clearTimeout(delay) })
})

function choose(stock: StockId | null) {
  if (busy.value) return
  failedCode.value = ''
  selected.value = stock
  query.value = ''
  resetReport()
}
async function addSelected() {
  const stock = selected.value
  if (!stock || adding.value || saved.value || props.watchLocked || props.watchFull) return
  adding.value = stock.code
  failedCode.value = ''
  try {
    const success = await props.addToWatchlist(stock)
    if (selected.value?.code !== stock.code) return
    if (!success) failedCode.value = stock.code
    const index = choices.value.findIndex(item => item.code === stock.code)
    if (index >= 0) page.value = Math.floor(index / pageSize) + 1
  } finally {
    adding.value = ''
  }
}
function selectFocus(item: typeof presets[number]) {
  if (busy.value || (focus.value.id === item.id && !unsupported.value)) return
  focus.value = item
  resetReport()
}
function resetReport() {
  unsupported.value = false
  facts.value = null
  charts.value = null
  writer.reset()
  error.value = status.value = ''
}
function stop() {
  request?.abort()
  request = null
  writer.stop()
  busy.value = false
  status.value = '已停止'
}
onUnmounted(stop)

function receive(...[event, value]: AnalysisEvent) {
  if (event === 'status') status.value = value
  if (event === 'facts') {
    facts.value = value
    status.value = '正在生成分析…'
  }
  if (event === 'charts') charts.value = value
  if (event === 'delta') writer.append(value)
  if (event === 'done') writer.finish()
  if (event === 'unsupported') {
    stop()
    resetReport()
    unsupported.value = true
    status.value = '未生成报告'
  }
  if (event === 'failure' || event === 'fallback') {
    error.value = value
    writer.skip()
    stop()
  }
}
async function analyze() {
  if (!selected.value || busy.value || props.preview) return
  const current = new AbortController()
  request = current
  busy.value = true
  resetReport()
  status.value = '正在连接…'
  try {
    const response = await fetch('/api/ai/technical', {
      method: 'POST', credentials: 'include', signal: current.signal,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ code: selected.value.code, focus: focus.value.id } satisfies TechnicalRequest),
    })
    await readAnalysis(response, (...args) => {
      if (current === request) receive(...args)
    })
  } catch (e) {
    if (current !== request) return
    if ((e as Error).message === 'expired') emit('expired')
    receive('failure', '分析暂时中断，请稍后再试。')
  }
}
</script>

<template>
  <main class="wrap analysis">
    <div class="heading"><h2>技术分析大师</h2><small>A 股</small></div>
    <div class="analysis-grid">
      <section class="settings">
        <div class="panel-head">
          <h3><span><Crosshair :size="18" /></span>选择股票</h3>
          <small>沪 · 深 · 北</small>
        </div>
        <div v-if="selected" class="chosen">
          <div class="stock-identity">
            <strong :title="selectedName">{{ selectedName }}</strong><small v-if="selectedName !== selected.code">{{ selected.code }}</small>
            <small class="chosen-sector" :title="selectedIndustry">所属行业 · {{ selectedIndustry || (loadingIndustries ? '加载中…' : '暂无数据') }}</small>
          </div>
          <button class="watch-add" :class="{ saved }" :disabled="saved || watchLocked || watchFull || !!adding"
            :aria-busy="adding === selected.code" aria-live="polite" @click="addSelected">
            <LoaderCircle v-if="adding === selected.code" class="saving" :size="15" />
            <Star v-else :size="15" :fill="saved ? 'currentColor' : 'none'" />
            {{ saved ? '已自选' : adding === selected.code ? '加入中' : watchFull ? '自选已满' : '加入自选' }}
          </button>
          <button class="clear-stock" :disabled="busy" aria-label="更换股票" @click="choose(null); $nextTick(() => stockInput?.focus())"><X :size="17" /></button>
        </div>
        <div v-else class="lookup" @click="stockInput?.focus()">
          <Search :size="18" /><input ref="stockInput" v-model="query" maxlength="40" placeholder="搜索 A 股名称或代码"
            aria-label="分析股票" @keydown.enter="results.length && choose(results[0]!)" />
          <button v-if="query" aria-label="清空股票搜索" @click="query = ''"><X :size="16" /></button>
        </div>
        <div v-if="!selected && query.trim()" class="results">
          <small v-if="hint">{{ hint }}</small>
          <button v-for="s in results" :key="s.code" @click="choose(s)">
            {{ s.name }} <span v-if="industryOf(s)" class="sector-label">{{ industryOf(s) }}</span><small>{{ s.code }}</small>
          </button>
        </div>
        <div v-else-if="choices.length" class="shortcuts">
          <div class="watch-head">
            <small>我的自选 · {{ choices.length }} 只</small>
            <div v-if="pages > 1" class="pager">
              <button :disabled="page === 1" aria-label="上一页自选股" @click="page--"><ChevronLeft :size="15" /></button>
              <small aria-live="polite">{{ page }} / {{ pages }}</small>
              <button :disabled="page === pages" aria-label="下一页自选股" @click="page++"><ChevronRight :size="15" /></button>
            </div>
          </div>
          <div class="stocks" :class="{ paged: pages > 1 }">
            <button v-for="s in pageStocks" :key="s.code" :title="[s.name, s.code, industryOf(s)].filter(Boolean).join(' · ')"
              :disabled="busy" :aria-pressed="s.code === selected?.code"
              @click="s.code !== selected?.code && choose(s)">
              <span>{{ s.name }}</span><small>{{ industryOf(s) || '—' }}</small>
            </button>
          </div>
        </div>
        <p v-if="selected && !saved && watchError && (watchLocked || failedCode === selected.code)"
          class="watch-feedback" role="alert">
          {{ watchError }} <button v-if="watchLocked" @click="emit('retry-watch')">重新同步</button>
        </p>
        <h3 class="focus-title">关注重点</h3>
        <div class="presets">
          <button v-for="item in presets" :key="item.id" :aria-pressed="focus.id === item.id"
            :disabled="busy" @click="selectFocus(item)">{{ item.label }}</button>
        </div>
        <div class="prompt-preview" aria-live="polite">
          <small><LockKeyhole :size="13" />预设问题</small>
          <strong>{{ focus.topic }}</strong>
          <p>{{ focus.description }}</p>
        </div>
        <a class="primary" v-if="preview" href="#/login">登录后使用 AI洞察 <ArrowRight :size="16" /></a>
        <button class="primary" v-else-if="busy" @click="stop"><Square :size="14" /> 停止生成</button>
        <button ref="startButton" class="primary" v-else :disabled="!selected" @click="analyze">
          {{ answer ? '重新分析' : '开始分析' }} <ArrowRight :size="16" />
        </button>
        <p class="privacy">提交后，所选股票的代码、技术指标和预设问题将发送给第三方 AI 服务。</p>
      </section>
      <section class="report">
        <div class="panel-head">
          <h3><span><FileChartColumn :size="18" /></span>技术分析报告</h3>
          <SkipTyping v-if="canSkip" @skip="writer.skip" />
          <small role="status" v-else-if="!error" :class="{ ready: selected && !status, generating: busy }">
            {{ status || (selected ? '待分析' : '待选股') }}
          </small>
        </div>
        <AnalysisFacts v-if="facts" :facts="facts" :industry="selectedIndustry" />
        <p v-if="error" class="failure" role="alert">{{ error }}</p>
        <div v-if="unsupported" class="intro guidance">
          <span class="compass"><Compass :size="28" /></span>
          <strong>请选择技术分析方向</strong>
          <p>当前仅支持个股技术面分析。为{{ selectedName }}选择一个问题，再点击「开始分析」。</p>
          <div class="suggestions">
            <button v-for="item in presets" :key="item.id"
              @click="selectFocus(item); $nextTick(() => startButton?.focus())">
              <b>{{ item.label }}</b><span>{{ item.topic }}</span><ChevronRight :size="16" />
            </button>
          </div>
        </div>
        <AnalysisReport v-else-if="answer || busy || (error && charts)" :answer="answer" :busy="busy"
          :facts="facts" :charts="charts" :dark="dark" :focus="focus.id" />
        <div v-else-if="!error" class="intro">
          <AnalysisIllustration />
          <strong><template v-if="selected">{{ selectedName }} · </template>{{ focus.title }}</strong>
          <p v-if="!selected">搜索股票或从自选股中选择，查看日线、周线和月线的信号。</p>
          <p v-else>{{ preview ? '登录后即可生成报告。' : '确认关注重点后，即可生成报告。' }}</p>
          <div class="scope">
            <div><ChartCandlestick :size="19" /><b>趋势</b><small>均线 · 布林带</small></div>
            <div><Activity :size="19" /><b>动能</b><small>MACD · KDJ · RSI</small></div>
            <div><ChartNoAxesColumn :size="19" /><b>量价</b><small>成交量 · 历史区间</small></div>
          </div>
        </div>
        <footer>AI 生成内容仅供研究参考，行情可能延迟，不构成投资建议。</footer>
      </section>
    </div>
  </main>
</template>

<style scoped>
.heading, .panel-head, .lookup, .chosen, .primary, .scope, .watch-head, .pager {
  display: flex;
  align-items: center;
  gap: 10px;
}
.heading { margin-bottom: 18px }
.analysis-grid { display: grid; grid-template-columns: clamp(320px,30%,400px) minmax(0,1fr); gap: 20px }
.analysis section { padding: clamp(16px, 1.7vw, 24px); min-width: 0 }
.settings { align-self: start }
.panel-head, .watch-head { justify-content: space-between }
.panel-head { border-bottom: 1px solid var(--border); padding-bottom: 16px; flex-wrap: wrap }
.panel-head h3 { font-size: 17px; gap: 10px; margin: 0; letter-spacing: .02em }
.panel-head h3 span {
  display: grid; place-items: center; width: 32px; height: 32px;
  background: var(--soft); color: var(--blue); border-radius: 9px;
}
.panel-head small { font-size: 12px }
.panel-head [role=status] { display: flex; align-items: center; gap: 7px }
.panel-head [role=status]::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: currentColor }
.ready, .generating { color: var(--blue) }
.lookup, .chosen {
  width: 100%;
  padding: 12px;
  background: var(--paper);
  border: 1px solid var(--border);
  border-radius: 9px;
  color: var(--ink);
}
.lookup, .chosen { margin-top: 18px; min-height: 46px; font-size: 14px }
.lookup { color: var(--muted); cursor: text }
.lookup:focus-within {
  border-color: var(--blue); outline: none; background: var(--surface);
  box-shadow: 0 0 0 3px var(--soft);
}
.lookup input { min-width: 0; flex: 1; outline: none; color: var(--ink) }
.lookup input::placeholder { color: var(--muted) }
.chosen { background: var(--soft); color: var(--blue); padding: 10px 8px 10px 13px; gap: 6px }
.stock-identity { flex: 1; min-width: 0; display: grid; gap: 3px }
.stock-identity strong { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; font-size: 15px }
.stock-identity small { font-size: 12px }
.watch-add, .clear-stock { display: inline-flex; align-items: center; justify-content: center; flex: none }
.watch-add {
  background: var(--surface); border: 1px solid color-mix(in srgb, var(--blue) 26%, var(--surface));
  border-radius: 8px; min-width: 94px; min-height: 34px; gap: 5px; font-size: 13px; font-weight: 600;
}
.watch-add:enabled:hover { background: #2056dc; color: white }
.watch-add:disabled { cursor: default }
.watch-add.saved { opacity: 1; color: var(--ink); border-color: var(--border) }
.watch-add.saved svg { color: #eda923 }
.clear-stock { color: var(--muted); height: 32px; width: 28px; border-radius: 6px }
.clear-stock:enabled:hover { background: var(--surface); color: var(--blue) }
.watch-feedback { color: var(--warning); font-size: 13px; line-height: 1.6; margin: 10px 0 0 }
.watch-feedback button { color: var(--blue) }
@media (prefers-reduced-motion: no-preference) {
  .saving { animation: watch-spin 1s linear infinite }
}
@keyframes watch-spin { to { transform: rotate(360deg) } }
.results { max-height: 220px; overflow: auto; padding: 10px 0 }
.results button { display: flex; align-items: center; gap: 6px; width: 100%; padding: 10px 6px }
.results button small { margin-left: auto; flex: none }
.results .sector-label { max-width: 38%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis }
.chosen-sector { overflow-wrap: anywhere }
.results button:hover { background: var(--soft) }
.shortcuts { margin-top: 14px }
.watch-head { min-height: 24px; margin-bottom: 8px }
.pager { gap: 4px }
.pager button { width: 26px; height: 26px; color: var(--muted); border-radius: 6px }
.pager button:disabled { cursor: default; opacity: .35 }
.pager small { min-width: 38px; font-size: 12px; text-align: center }
.stocks { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px }
.stocks.paged { grid-template-rows: repeat(3, 48px) }
.stocks button, .presets button { font-size: 13px; border: 1px solid var(--border); border-radius: 7px }
.stocks button { height: 48px; padding: 0 4px }
.stocks button > * { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
.stocks button small { margin-top: 3px; font-size: 11px }
.shortcuts button:enabled:hover, .presets button:enabled:hover { background: var(--soft); color: var(--blue) }
.stocks button[aria-pressed=true] { color: var(--blue); background: var(--soft); border-color: transparent; font-weight: 600 }
.settings .focus-title { margin: 21px 0 0; padding-top: 18px; border-top: 1px solid var(--border); font-size: 15px }
.presets { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-top: 12px }
.presets button { padding: 10px }
.presets button[aria-pressed=true] { color: var(--blue); background: var(--soft); border-color: var(--blue); font-weight: 600 }
.prompt-preview {
  background: var(--paper); border-radius: 9px; padding: 13px 14px;
  margin: 14px 0 18px; font-size: 14px; line-height: 1.6;
}
.prompt-preview small { display: flex; gap: 5px; align-items: center; font-size: 12px; margin-bottom: 5px }
.prompt-preview p { margin: 4px 0 0; color: var(--muted); font-size: 13px; line-height: 1.7 }
.primary { background: #2056dc; color: white; border-radius: 9px; justify-content: center; width: 100%; padding: 13px; font-weight: 600 }
.primary:disabled { cursor: not-allowed }
.primary:not(:disabled):hover { background: #1749bd }
.privacy, .analysis footer { font-size: 12px; line-height: 1.7; color: var(--muted); margin: 12px 0 0 }
.report { display: flex; flex-direction: column; container-type: inline-size }
.intro { flex: 1; padding: 36px 0 50px; text-align: center; display: grid; justify-items: center; align-content: center; gap: 10px }
.intro strong { font-size: clamp(21px, 3cqw, 26px); letter-spacing: .02em; line-height: 1.45; text-wrap: balance }
.intro p { font-size: 14px; color: var(--muted); line-height: 1.8; margin: 0; text-wrap: balance }
.compass {
  color: var(--blue); background: var(--soft); width: 56px; height: 56px;
  display: grid; place-items: center; border-radius: 50%; margin-bottom: 8px;
}
.guidance p { max-width: 30em }
.suggestions { display: grid; width: min(100%, 430px); margin-top: 12px; gap: 8px }
.suggestions button {
  display: grid; grid-template-columns: auto 1fr auto; align-items: center; text-align: left;
  border: 1px solid var(--border); border-radius: 9px; padding: 14px 16px; gap: 14px; font-size: 14px;
}
.suggestions b { color: var(--blue) }
.suggestions svg { color: var(--muted) }
.suggestions button:is(:hover, :focus-visible) { background: var(--soft); border-color: var(--blue) }
.scope { width: min(100%, 520px); gap: 0; margin-top: 26px }
.scope div {
  display: grid; grid-template-columns: auto auto; gap: 8px 7px;
  align-items: center; justify-content: center; flex: 1; font-size: 14px;
}
.scope div + div { border-left: 1px solid var(--border) }
.scope small { grid-column: 1 / -1; font-size: 12px }
.scope svg { color: var(--blue); justify-self: end }
.scope b { justify-self: start }
@container (max-width: 390px) {
  .suggestions button { font-size: 13px; gap: 6px; padding: 12px 8px }
  .scope { flex-direction: column; gap: 14px; margin-top: 16px }
  .scope div { grid-template-columns: 22px 50px 1fr; text-align: left; width: 215px }
  .scope div + div { border: 0 }
  .scope small { grid-column: auto }
}
.failure { color: var(--warning); margin: 24px 0 }
.analysis footer { border-top: 1px solid var(--border); padding-top: 14px; margin-top: auto }
@media (max-width: 800px) {
  .analysis-grid { grid-template-columns: minmax(0, 1fr); gap: 12px }
  .intro { padding: 26px 0 }
  .settings .lookup input { font-size: 16px }
}
</style>
