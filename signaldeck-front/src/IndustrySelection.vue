<script setup lang="ts">
import type { AnalysisSettings, CandleRow } from './types/ui'
import type { Candidate, CombinedView, FinancialRow, SelectionResult, SelectionRoutes, SelectionScore, SelectionView } from './types/selection'
import type { ExplainRequest } from './types/analysis'
type PickRow = Candidate & { finance?: FinancialRow }
type Comparison = Omit<CombinedView, 'state'> & {state: CombinedView['state'] | 'LOADING'}
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
import { Plus, Star, Sparkles, RefreshCw, Clock3, CalendarClock } from 'lucide-vue-next'
import { selectionTiming } from './selectionTiming'
import IndustryPicker from './IndustryPicker.vue'
import { readAnalysis } from './analysisStream'
import { useTypewriter } from './useTypewriter'
import SkipTyping from './SkipTyping.vue'
import BoardBadge from './BoardBadge.vue'
import FinancialPanel from './FinancialPanel.vue'
import { financialSummary } from './financialSummary'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const props = defineProps<AnalysisSettings>()
const emit = defineEmits(['expired', 'analyze', 'retry-watch'])
const industry = defineModel<string>('industry', {required:true})
const boards = ref<[string,string][]>([])
const view = ref<SelectionView|null>(null)
const problem = ref('')
const loading = ref(false)
const pick = ref<PickRow|null>(null)
const rows = ref<CandleRow<number>[]>([])
const chartError = ref(false)
const adding = ref(false)
const addError = ref(false)
const writer = useTypewriter(() => { explaining.value = false })
const { text: answer, canSkip } = writer
const status = ref('')
const explaining = ref(false)
const report = computed(() => view.value?.published)
const combined = ref<Comparison|null>(null)
const mode = ref(false)
const ready = computed(() => mode.value && combined.value?.state === 'COMBINED')
const now = ref(Date.now())
const timing = computed(() => selectionTiming(view.value, ready.value ? combined.value : null,
  now.value, loading.value, problem.value))
const candidates = computed<PickRow[]>(() => ready.value ? combined.value!.entries.map(({stock,rank,finance}) =>
  ({ ...stock, rank, finance })) : report.value?.candidates || [])
const finance = computed(() => pick.value?.finance)
const summary = computed(() => finance.value ? financialSummary(finance.value.facts, combined.value!.medians) : { strengths: [], risks: [] })
const rankText = (s: PickRow) => {
  const delta = s.finance!.oldRank - s.rank
  return (s.finance!.oldPick ? '' : '新入选 · ') + '技术榜第 ' + s.finance!.oldRank + ' 名 · ' +
    (delta ? (delta > 0 ? '上升 ' : '下降 ') + Math.abs(delta) + ' 名' : '名次不变')
}
const messages: Record<string,string> = {
  PENDING: '该行业尚未同步财报。首次生成可能需要几分钟，期间可继续查看技术榜。',
  GENERATING: '正在逐只核对财报，完成后自动切换至综合榜。当前展示技术榜。',
  FINANCIAL_SECTOR: '金融行业暂不采用通用财报评分，当前展示技术榜。',
  LOW_COVERAGE: '财报有效样本不足 10 只或覆盖率低于 90%，当前展示技术榜。',
  UNAVAILABLE: '暂时无法获取财报，当前展示技术榜。请稍后刷新。',
  STALE: '已有新批次，请刷新榜单。',
  BUSY: '生成任务较多或操作频繁，请稍后重试。当前展示技术榜。',
  LOADING: '正在查询综合榜…',
}
let comparison: AbortController | undefined, retry: number
function stopComparison() {
  clearTimeout(retry)
  comparison?.abort()
  combined.value = null
}
async function queryComparison(start = false) {
  stopComparison()
  const ctrl = comparison = new AbortController()
  const id = report.value!.runId
  combined.value = { state: 'LOADING', entries: [], runId: id, period: null, complete: 0, medians: {}, publishedAt: null }
  try {
    const data = await get(`boards/${industry.value}/combined/${id}`, ctrl.signal, start ? 'POST' : 'GET')
    if (ctrl.signal.aborted || id !== report.value?.runId) return
    if (data.runId !== id) throw new Error('mismatch')
    combined.value = data
    if (ready.value) choose(candidates.value.find(s => s.code === pick.value?.code) || candidates.value[0])
    if (data.state === 'GENERATING') retry = setTimeout(() => queryComparison(), 5000)
  } catch (e) {
    if (ctrl.signal.aborted) return
    if ((e as Error).message === 'expired') return emit('expired')
    combined.value = { state: 'UNAVAILABLE', entries: [], runId: id, period: null, complete: 0, medians: {}, publishedAt: null }
  }
}
function switchMode(next: boolean) {
  if (mode.value === next) return
  mode.value = next
  if (next) queryComparison()
  else {
    stopComparison()
    choose(candidates.value.find(s => s.code === pick.value?.code) || candidates.value[0])
  }
}
const score = computed(() => pick.value?.score)
const metrics = computed(() => score.value?.metrics)
const saved = computed(() => props.stocks.some(s => s.code === pick.value?.code))
const parts: [keyof SelectionScore["parts"],string,number][] = [['trend','趋势',3],['relative','相对强度',2.5],['activity','量价配合',1.5],['liquidity','流动性',1],['protection','回撤控制',2]]
const states: Record<string,string> = {
  GENERATING: '正在核对成分股和收盘行情，完成后会自动更新。',
  BUSY: '生成任务较多，请稍后重试。',
  UNAVAILABLE: '行业数据暂未就绪，请稍后重试。',
  LOW_COVERAGE: '有效样本不足 10 只或覆盖率低于 90%，本期暂不发布。',
}
const signed = (x: number) => (x > 0 ? '+' : '') + x.toFixed(2)
const tone = (x: number) => x > 0 ? 'up' : x < 0 ? 'down' : ''
function brief(s: SelectionScore) {
  const m = s.metrics
  const reason = s.parts.trend === 3 ? '中期均线上行' : m.relative20 > 0 ? '表现领先行业'
    : m.risingShare > .5 ? '上涨日成交活跃' : '成交额较高'
  const risk = m.deviation > 10 ? '偏离均线较大' : s.risks.some(r => r.includes('放量下跌')) ? '放量下跌'
    : m.relative20 > 0 && report.value!.benchmark < 0 ? '行业同期下跌' : '回撤 ' + m.drawdown.toFixed(2) + '%'
  return reason + ' · ' + risk
}
const date = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' })
let listing: AbortController | undefined, chart: AbortController | undefined, ai: AbortController | undefined, poll: number

async function get<P extends keyof SelectionRoutes>(path: P, signal: AbortSignal, method = 'GET'): Promise<SelectionResult<P>> {
  const response = await fetch('/api/selection/' + path, {
    method, cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(16000)]),
  })
  if (response.status === 401) throw new Error('expired')
  const result = await response.json()
  if (result.code === 40100) throw new Error('expired')
  if (!response.ok || result.code !== 0 || !result.data) throw new Error('unavailable')
  return result.data
}

// 切换行业、重试或离开页面时，同时停止旧轮询和旧标的的解读。
async function load() {
  clearTimeout(poll)
  listing?.abort()
  const ctrl = listing = new AbortController()
  problem.value = ''
  loading.value = true
  try {
    if (!boards.value.length) {
      const catalog = await get('boards', ctrl.signal)
      if (ctrl.signal.aborted) return
      boards.value = Object.entries(catalog).sort((a,b) => a[1].localeCompare(b[1], 'zh-CN'))
      if (!boards.value.length) throw new Error('empty')
      if (!industry.value) {
        industry.value = boards.value.find(([,name]) => name === '半导体')?.[0] || boards.value[0]![0]
        return
      }
    }
    if (!boards.value.some(([id]) => id === industry.value)) throw new Error('unsupported')
    const data = await get(`boards/${industry.value}`, ctrl.signal)
    if (ctrl.signal.aborted) return
    const changed = data.published?.runId !== report.value?.runId
    view.value = data
    if (changed) {
      stopComparison()
      choose(report.value?.candidates[0])
    }
    if (mode.value && report.value && !ready.value && data.state !== 'GENERATING') queryComparison()
    if (data.state === 'GENERATING') poll = setTimeout(load, 3000)
  } catch (e) {
    if (ctrl.signal.aborted) return
    if ((e as Error).message === 'expired') return emit('expired')
    problem.value = (e as Error).message === 'unsupported' ? '该行业暂不支持，请切换行业。' : '暂时无法获取选股数据，请稍后重试。'
  } finally {
    if (!ctrl.signal.aborted) loading.value = false
  }
}

watch(industry, () => {
  stopComparison()
  view.value = null
  choose(null)
  load()
})
let clock: number
onMounted(() => {
  if (!props.preview) {
    load()
    clock = setInterval(() => { now.value = Date.now() }, 15000)
  }
})
onUnmounted(() => {
  clearInterval(clock)
  stopComparison()
  listing?.abort()
  chart?.abort()
  ai?.abort()
  clearTimeout(poll)
})

function stopExplanation() {
  ai?.abort()
  writer.stop()
  explaining.value = false
  status.value = '已停止'
}

async function choose(stock?: PickRow | null) {
  chart?.abort()
  ai?.abort()
  writer.reset()
  status.value = ''
  explaining.value = chartError.value = addError.value = false
  rows.value = []
  pick.value = stock ?? null
  if (!stock) return
  const ctrl = chart = new AbortController()
  const run = report.value!
  try {
    const data = await get(`runs/${run.runId}/stocks/${stock.code}${stock.finance ? '?combined=true' : ''}`, ctrl.signal)
    if (ctrl.signal.aborted) return
    if (data.runId !== run.runId || data.stock.code !== stock.code || data.candles.length !== 61 ||
        date.format(data.candles.at(-1)!.date_ms) !== run.date) throw new Error('mismatch')
    rows.value = data.candles.slice(-60).map(c => ({
      label: date.format(c.date_ms), volume: c.volume,
      candle: [c.open_price, c.close_price, c.low_price, c.high_price],
    }))
  } catch (e) {
    if (ctrl.signal.aborted) return
    if ((e as Error).message === 'expired') emit('expired')
    chartError.value = true
  }
}

async function add() {
  if (adding.value || saved.value || props.watchFull || props.watchLocked) return
  const stock = pick.value!
  adding.value = true
  try {
    const ok = await props.addToWatchlist({ code: stock.code, name: stock.name })
    if (pick.value === stock) addError.value = !ok
  } catch {
    if (pick.value === stock) addError.value = true
  } finally { adding.value = false }
}

async function explain() {
  if (explaining.value) return
  const ctrl = ai = new AbortController()
  writer.reset()
  explaining.value = true
  status.value = '正在生成解读…'
  let content = ''
  let generated = false
  let complete = false
  try {
    const response = await fetch('/api/selection/explain', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      signal: AbortSignal.any([ctrl.signal, AbortSignal.timeout(100000)]),
      body: JSON.stringify({ runId: report.value!.runId, code: pick.value!.code, combined: !!finance.value } satisfies ExplainRequest),
    })
    await readAnalysis(response, (event, text) => {
      if (ctrl.signal.aborted) return
      if (event === 'delta') content += text
      if (event === 'status') generated = true
      if (event === 'done') complete = true
      if (event === "status" || event === "failure" || event === "fallback") status.value = text
    })
    if (ctrl.signal.aborted) return
    if (!complete || !content) {
      explaining.value = false
      return
    }
    status.value = ''
    // 当前接口仅在新生成时推送 status，命中已核验缓存时直接返回 delta 和 done。
    writer.append(content)
    if (!generated) writer.skip()
    writer.finish()
  } catch (e) {
    if (ctrl.signal.aborted) return
    explaining.value = false
    if ((e as Error).message === 'expired') emit('expired')
    status.value = 'AI 解读暂时不可用，请稍后重试。'
  }
}
</script>

<template>
  <main class="wrap screening">
    <section v-if="preview" class="notice">登录后可按行业筛选股票，查看评分依据及风险。 <a href="#/login">去登录</a></section>
    <template v-else>
      <section class="overview">
        <div class="overview-strip">
        <IndustryPicker v-if="boards.length" v-model="industry" :boards="boards" />
        <template v-if="report">
          <span>行业近 20 日 <b :class="tone(report.benchmark)">{{ signed(report.benchmark) }}%</b></span>
          <span>成分股 <b>{{ report.total }} 只</b></span>
          <span>有效样本 <b>{{ report.scored }} 只</b></span>
          <span>覆盖率 <b>{{ (report.coverage * 100).toFixed(1) }}%</b></span>
          <details><summary>剔除 {{ report.excluded }} 只 · 待核验 {{ report.missing }} 只</summary>
            <div v-if="!report.excluded && !report.missing">全部成分股已评分</div>
            <div v-for="(n,reason) in report.gaps" :key="reason">{{ reason }} {{ n }} 只</div>
          </details>
        </template>
        <span v-else-if="loading">正在加载行业数据…</span>
        <button type="button" aria-label="刷新榜单" title="检查最新榜单" :disabled="loading" @click="load"><RefreshCw :size="16" /></button>
        </div>
        <div class="freshness" role="status">
          <span class="badge" :class="timing.tone">{{ timing.label }}</span>
          <span v-if="report">{{ report.date }} 收盘</span>
          <span class="stamp"><Clock3 :size="15" />{{ ready ? '综合榜' : '技术榜' }}更新于 <b>{{ timing.updated }}</b></span>
          <span class="upcoming"><CalendarClock :size="15" />下次更新 <b>{{ timing.next }}</b></span>
        </div>
      </section>
      <div v-if="problem || states[view?.state ?? '']" class="notice" role="status">
        {{ problem || states[view!.state] }}
        <template v-if="view?.withheld">有效样本 {{ view.withheld.scored }} 只，覆盖率 {{ (view.withheld.coverage*100).toFixed(1) }}%。</template>
        <b v-if="report">以下为历史榜单，截止 {{ report.date }}。</b>
        <button v-if="problem || view?.state !== 'GENERATING'" @click="load">重试</button>
      </div>
      <div v-if="report" class="rank-bar between">
        <div class="switch" role="group" aria-label="评分方式">
          <button :aria-pressed="!mode" @click="switchMode(false)">技术榜</button>
          <button :aria-pressed="mode" @click="switchMode(true)">综合榜</button>
        </div>
        <span v-if="ready">技术面 75%&#x3000;<span class="violet">财报 25%</span>&#x3000;财报覆盖 {{ combined!.complete }} / {{ report.scored }} 只</span>
        <span v-else-if="mode" role="status">{{ messages[combined?.state ?? ''] || '等待技术榜更新' }}
          <button v-if="['PENDING','BUSY'].includes(combined?.state ?? '')" @click="queryComparison(true)">生成综合榜</button>
        </span>
        <span v-else>按趋势、相对强度、量价、流动性与回撤评分</span>
      </div>
      <div v-if="report" class="screen-grid">
        <section class="candidates">
          <div class="between"><h3>{{ ready ? '综合候选' : '技术候选' }}</h3><small>评分 ≥ 7.0 · 最多 5 只</small></div>
          <div class="pick columns"><span>排名</span><span>名称</span><span>超额(百分点)</span><span>评分</span></div>
          <button class="pick" v-for="s in candidates" :key="s.code" :aria-pressed="pick?.code === s.code" @click="pick !== s && choose(s)">
            <span>{{ s.rank }}</span>
            <b>
              <span class="stock-name" :title="s.name">
                <span class="name-text">{{ s.name }}</span><BoardBadge :code="s.code" />
              </span>
              <small>{{ s.code }}</small>
            </b>
            <span :class="tone(s.score.metrics.relative20)">{{ signed(s.score.metrics.relative20) }}</span>
            <strong>{{ (s.finance?.total ?? s.score.raw).toFixed(ready ? 2 : 1) }}</strong>
            <small>{{ ready ? rankText(s) : brief(s.score) }}</small>
          </button>
          <p v-if="!pick">本期没有同时满足评分和风险条件的股票。</p>
          <details v-if="report.filtered.length" class="filtered">
            <summary>技术风险过滤 · {{ report.filtered.length }} 只</summary>
            <p v-for="s in report.filtered" :key="s.code">
              <b class="stock-name">{{ s.name }}<BoardBadge :code="s.code" /></b>&#x3000;{{ s.score.raw.toFixed(1) }} 分
              <br>{{ s.score.exclusions.join('，') }}
            </p>
          </details>
        </section>
        <section v-if="pick && score && metrics" class="sheet">
          <div class="between">
            <h2>{{ pick.name }} <small>{{ pick.code }}</small>
              <BoardBadge :code="pick.code" full />
              <span class="sector-label" :title="'所属行业 · ' + report.name">{{ report.name }}</span>
              <small>行业第 {{ pick.rank }} / {{ ready ? combined!.complete : report.scored }}</small>
            </h2>
            <div class="pick-actions">
              <button :disabled="adding || saved || watchFull || watchLocked" @click="add">
                <component :is="saved ? Star : Plus" :size="16" />{{ saved ? '已自选' : adding ? '添加中' : watchFull ? '自选已满' : '加入自选' }}
              </button>
              <button @click="emit('analyze', { code: pick.code, name: pick.name, industry: report.name })">个股分析</button>
            </div>
          </div>
          <p v-if="watchError || addError">{{ watchError || '加入失败，请稍后重试。' }} <button @click="emit('retry-watch')">同步自选</button></p>
          <div v-if="finance" class="composition">
            <div><small>综合评分</small><strong>{{ finance.total.toFixed(2) }}</strong> / 10</div>
            <div><small>技术贡献</small><b>{{ (score.raw * .75).toFixed(2) }}</b> / 7.5</div>
            <div><small>财报贡献</small><b class="violet">{{ (finance.total - score.raw * .75).toFixed(2) }}</b> / 2.5</div>
          </div>
          <div class="visual">
            <div class="plot">
              <h3>日 K&#x3000;<small>前复权 · 近 60 个交易日</small></h3>
              <Chart v-if="rows.length" :rows="rows" :stock="{name:pick.name, change:rows.at(-1)!.candle[1]-rows.at(-2)!.candle[1]}" :dark="dark" :period="1" :selection="true" />
              <div v-else class="chart-status"><button v-if="chartError" @click="choose(pick)">走势加载失败，点击重试</button><span v-else>正在加载走势…</span></div>
            </div>
            <div class="scores">
              <div class="between"><h3>技术评分</h3><div><strong>{{ score.raw.toFixed(1) }}</strong><small> / 10</small></div></div>
              <div class="metric" v-for="[key,label,max] in parts" :key="key">
                <span>{{ label }}</span><div><i :style="{width: score.parts[key]/max*100+'%'}"></i></div>
                <b>{{ score.parts[key].toFixed(1) }} <small>/ {{ max.toFixed(1) }}</small></b>
              </div>
              <details><summary>查看计算依据</summary>
                <p>收盘 {{ metrics.close.toFixed(2) }}，MA20 为 {{ metrics.ma20.toFixed(2) }}，5 日前为 {{ metrics.previousMa20.toFixed(2) }}，MA60 为 {{ metrics.ma60.toFixed(2) }}。</p>
                <p>近 20 日涨跌 {{ signed(metrics.return20) }}%，相对行业 {{ signed(metrics.relative20) }} 个百分点。10 日上涨日成交额占比 {{ (metrics.risingShare*100).toFixed(1) }}%，20 日成交额中位数 {{ metrics.medianYi.toFixed(2) }} 亿元。最大回撤 {{ metrics.drawdown.toFixed(2) }}%。</p>
              </details>
            </div>
          </div>
          <FinancialPanel v-if="finance && combined?.period" :row="finance" :period="combined.period" :medians="combined.medians" />
          <div class="notes"><h3>入选依据与风险</h3>
            <p><b>入选依据</b>{{ [...summary.strengths, ...score.reasons].join('。') }}。</p>
            <p><b>风险提示</b>{{ [...summary.risks, ...score.risks].join('。') }}。</p>
            <p><b>失效条件</b>{{ finance ? '综合分低于 7 分、触发技术风险过滤或跌出合格候选前五名时退出。' : score.invalidation.join('。') + '。' }}</p>
          </div>
          <div class="interpret">
            <div class="between">
              <b><Sparkles :size="17"/> {{ finance ? 'AI 综合解读' : 'AI 技术解读' }}</b>
              <SkipTyping v-if="canSkip" @skip="writer.skip" />
              <button v-else-if="explaining" @click="stopExplanation">停止生成</button>
              <button v-else-if="!answer" @click="explain">{{ status ? '重新获取' : '查看解读' }}</button>
            </div>
            <p aria-live="polite" :aria-busy="canSkip" :class="{ 'typing-caret': canSkip }">{{ answer || status || (finance ? '点击后将股票代码、行情及财报指标发送给第三方 AI 服务。' : '点击后将股票代码及行情指标发送给第三方 AI 服务。') }}</p>
          </div>
        </section>
      </div>
      <footer>内部研究 · 评分不代表上涨概率。{{ ready ? '财报存在披露滞后，综合权重仍在试验中。' : '技术榜未纳入财报。' }}证券状态未独立核验，未覆盖公告及盘中风险。AI 内容仅供参考。</footer>
    </template>
  </main>
</template>
<style scoped>
.screening { font-size: 14px; line-height: 1.65 }
.rank-bar { margin: 0 0 14px; color: var(--muted); font-size: 13px }
.switch { display: flex; padding: 3px; background: var(--surface); border: 1px solid var(--border); border-radius: 10px }
.switch button { padding: 6px 20px; font-size: 14px; color: var(--muted); border-radius: 7px }
.switch button[aria-pressed=true] { background: var(--blue); color: var(--surface); font-weight: 650 }
.composition { display: grid; grid-template-columns: repeat(3,1fr); margin-top: 18px; padding: 14px 0; border-radius: 10px; background: linear-gradient(115deg,var(--soft),var(--paper)); font-size: 12px; color: var(--muted) }
.composition div { padding-left: clamp(9px,3cqw,28px) }
.composition div + div { border-left: 1px solid var(--border) }
.composition small { display: block; font-size: 13px }
.composition strong,.composition b { color: var(--blue); font-size: clamp(18px,4cqw,26px); line-height: 1.3 }
.composition strong { color: var(--ink) }
.composition .violet,.violet { color: var(--ma10) }
.screening h3 { font-size: 17px }
.screening button, summary, a { color: var(--blue); cursor: pointer }
.screening button:disabled { opacity: .65; cursor: default }
.screening button:focus-visible, summary:focus-visible { outline: 2px solid var(--blue); outline-offset: -2px }
.overview-strip, .between, .pick-actions, .pick-actions button, .interpret b { display: flex; align-items: center; gap: 10px }
.overview-strip, .between { flex-wrap: wrap; justify-content: space-between }
.overview { margin-bottom: 16px; color: var(--muted) }
.overview-strip { padding: 14px 20px }
.overview-strip > button { display:grid; place-items:center; width:32px; height:32px; border-radius:8px }
.overview-strip > button:hover { background:var(--soft) }
.freshness {
  display:flex; flex-wrap:wrap; align-items:center; gap:10px 16px; padding:10px 20px;
  background:color-mix(in srgb,var(--paper) 65%,var(--surface)); border-top:1px solid var(--border);
  border-radius:0 0 14px 14px; font-size:13px; font-variant-numeric:tabular-nums;
}
.freshness span { display:inline-flex; align-items:center; gap:6px }
.freshness b { color:var(--ink); font-weight:550 }
.badge { color:var(--blue); font-weight:600; padding:2px 9px; border-radius:6px; background:color-mix(in srgb,currentColor 9%,transparent) }
.badge::before { content:''; width:6px; height:6px; border-radius:50%; background:currentColor }
.badge.current { color:var(--down) }
.badge.warning { color:var(--ma5) }
.stamp { padding-left:16px; border-left:1px solid var(--border) }
.upcoming { margin-left:auto }
.upcoming svg { color:var(--blue) }
.overview-strip b { margin-left: 5px }
.overview-strip b:not(.up,.down) { color: var(--ink) }
.screen-grid { display: grid; grid-template-columns: minmax(345px,35%) minmax(0,1fr); gap: 18px; align-items: start }
.candidates { overflow: hidden }
.candidates .between, .filtered, .notice { padding: 17px 20px }
.notice { background: var(--soft); margin-bottom: 16px; border-radius: 10px }
.notice button { margin-left: 10px }
.pick { display: grid; grid-template-columns: 36px 1fr 86px 53px; align-items: center; width: 100%; padding: 15px 18px; gap: 7px 0; text-align: left; border-top: 1px solid var(--border) }
.screening button.pick { color: var(--ink) }
.pick > span:first-child, .columns { color: var(--muted); font-size: 13px }
.pick .stock-name { display: flex; align-items: center; white-space: nowrap }
.filtered .stock-name { display: inline-flex; align-items: center }
.columns { background: var(--paper); padding-block: 9px }
.pick > :nth-child(n+3):not(small) { text-align: right }
.pick b { font-size: 16px; min-width: 0; overflow-wrap: anywhere }
.pick small { display: block; grid-column: 2/-1 }
.pick > small { overflow: hidden; white-space: nowrap; text-overflow: ellipsis }
.pick strong, .scores strong { font-size: 20px; color: var(--blue) }
.pick:hover:not(.columns), .pick[aria-pressed=true] { background: var(--soft) }
.pick[aria-pressed=true] { box-shadow: inset 3px 0 var(--blue) }
.filtered, .notes { border-top: 1px solid var(--border) }
.candidates > p { padding: 20px }
.filtered p, .scores p { margin: 10px 0; font-size: 13px; color: var(--muted) }
.sheet { padding: clamp(16px,1.8vw,26px); container-type: inline-size }
.pick-actions button, .interpret button { border: 1px solid var(--border); padding: 8px 13px; border-radius: 8px; font-weight: 600; gap: 5px }
.pick-actions button:last-child { color: var(--surface); background: var(--blue); border-color: var(--blue) }
.visual { display: grid; grid-template-columns: 1.5fr 1fr; gap: 24px; margin: 24px 0 }
.plot { min-width: 0; overflow: hidden }
.plot :deep(.chart) { height: 218px; min-height: 0; margin: 0 }
.plot :deep(.readout) { display: none }
.plot :deep(.averages) { margin: 6px 0; gap: 10px; font-size: 12px }
.chart-status { height: 244px; display: grid; place-items: center; color: var(--muted) }
.scores strong { font-size: 28px }
.scores summary { font-size: 13px; margin-top: 18px }
.metric { display: grid; grid-template-columns: 56px 1fr 64px; gap: 8px; align-items: center; margin-top: 16px; font-size: 13px }
.metric b { text-align: right }
.metric div, .metric i { display: block; height: 7px; border-radius: 4px; background: var(--border) }
.metric i { background: var(--blue) }
.notes { padding: 18px 0 8px }
.notes p { display: grid; grid-template-columns: 88px 1fr; margin: 13px 0; line-height: 1.8 }
.notes p:nth-of-type(2) b { color: var(--warning) }
.interpret { background: var(--soft); border-radius: 10px; padding: 16px 20px }
.interpret b { color: var(--blue); font-size: 16px }
.interpret p { margin: 6px 0 0; line-height: 1.85; white-space: pre-line; overflow-wrap: anywhere }
.screening footer { color: var(--muted); text-align: center; margin-top: 18px; font-size: 13px }
@container (max-width:650px) {
  .visual { grid-template-columns: minmax(0,1fr); gap: 12px }
  .notes p { grid-template-columns: 72px 1fr }
}
@media(max-width:950px) {
  .freshness { padding:12px 14px; gap:7px 12px; font-size:12px }
  .stamp { padding:0; border:0 }
  .upcoming { margin:0 }
  .screen-grid { grid-template-columns: minmax(0,1fr) }
  .overview-strip { padding: 14px; font-size: 13px }
  .pick { grid-template-columns: 32px minmax(0,1fr) 82px 42px; padding: 11px 13px }
  .pick b { font-size: 14px }
  .pick strong { font-size: 17px }
  .pick small { font-size: 12px }
  .candidates .between { padding: 14px }
}
@media(max-width:650px) {
  .stamp,.upcoming { width:100%; flex-wrap:wrap }
  .freshness b { margin-left:auto }
}
</style>
