<script setup>
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
import { Plus, Star, Sparkles, RefreshCw } from 'lucide-vue-next'
import IndustryPicker from './IndustryPicker.vue'
import { readAnalysis } from './analysisStream'
import BoardBadge from './BoardBadge.vue'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const props = defineProps({
  preview: Boolean, stocks: Array, dark: Boolean, addToWatchlist: Function,
  watchLocked: Boolean, watchFull: Boolean, watchError: String,
})
const emit = defineEmits(['expired', 'analyze', 'retry-watch'])
const industry = defineModel('industry')
const boards = ref([])
const view = ref(null)
const problem = ref('')
const loading = ref(false)
const pick = ref(null)
const rows = ref([])
const chartError = ref(false)
const adding = ref(false)
const addError = ref(false)
const answer = ref('')
const status = ref('')
const explaining = ref(false)
const report = computed(() => view.value?.published)
const score = computed(() => pick.value?.score)
const metrics = computed(() => score.value?.metrics)
const saved = computed(() => props.stocks.some(s => s.code === pick.value?.code))
const parts = [['trend','趋势',3],['relative','相对强度',2.5],['activity','量价配合',1.5],['liquidity','流动性',1],['protection','回撤控制',2]]
const states = {
  GENERATING: '正在核对成分股和收盘行情，完成后会自动更新。',
  BUSY: '生成任务较多，请稍后重试。',
  UNAVAILABLE: '行业数据暂未就绪，请稍后重试。',
  LOW_COVERAGE: '有效样本不足 10 只或覆盖率低于 90%，本期暂不发布。',
}
const signed = x => (x > 0 ? '+' : '') + x.toFixed(2)
const tone = x => x > 0 ? 'up' : x < 0 ? 'down' : ''
function brief(s) {
  const m = s.metrics
  const reason = s.parts.trend === 3 ? '中期均线上行' : m.relative20 > 0 ? '表现领先行业'
    : m.risingShare > .5 ? '上涨日成交活跃' : '成交额较高'
  const risk = m.deviation > 10 ? '偏离均线较大' : s.risks.some(r => r.includes('放量下跌')) ? '放量下跌'
    : m.relative20 > 0 && report.value.benchmark < 0 ? '行业同期下跌' : '回撤 ' + m.drawdown.toFixed(2) + '%'
  return reason + ' · ' + risk
}
const date = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' })
let listing, chart, ai, poll, typing

async function get(path, signal) {
  const response = await fetch('/api/selection/' + path, {
    cache: 'no-store', signal: AbortSignal.any([signal, AbortSignal.timeout(16000)]),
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
        industry.value = boards.value.find(([,name]) => name === '半导体')?.[0] || boards.value[0][0]
        return
      }
    }
    if (!boards.value.some(([id]) => id === industry.value)) throw new Error('unsupported')
    const data = await get('boards/' + industry.value, ctrl.signal)
    if (ctrl.signal.aborted) return
    const changed = data.published?.runId !== report.value?.runId
    view.value = data
    if (changed) choose(report.value?.candidates[0])
    if (data.state === 'GENERATING') poll = setTimeout(load, 3000)
  } catch (e) {
    if (ctrl.signal.aborted) return
    if (e.message === 'expired') return emit('expired')
    problem.value = e.message === 'unsupported' ? '该行业暂不支持，请切换行业。' : '暂时无法获取选股数据，请稍后重试。'
  } finally {
    if (!ctrl.signal.aborted) loading.value = false
  }
}

watch(industry, () => {
  view.value = null
  choose(null)
  load()
})
onMounted(() => { if (!props.preview) load() })
onUnmounted(() => {
  listing?.abort()
  chart?.abort()
  ai?.abort()
  clearTimeout(poll)
  clearInterval(typing)
})

async function choose(stock) {
  chart?.abort()
  ai?.abort()
  clearInterval(typing)
  answer.value = status.value = ''
  explaining.value = chartError.value = addError.value = false
  rows.value = []
  pick.value = stock
  if (!stock) return
  const ctrl = chart = new AbortController()
  const run = report.value
  try {
    const data = await get('runs/' + run.runId + '/stocks/' + stock.code, ctrl.signal)
    if (ctrl.signal.aborted) return
    if (data.runId !== run.runId || data.stock.code !== stock.code || data.candles.length !== 61 ||
        date.format(data.candles.at(-1).date_ms) !== run.date) throw new Error('mismatch')
    rows.value = data.candles.slice(-60).map(c => ({
      label: date.format(c.date_ms), volume: c.volume,
      candle: [c.open_price, c.close_price, c.low_price, c.high_price],
    }))
  } catch (e) {
    if (ctrl.signal.aborted) return
    if (e.message === 'expired') emit('expired')
    chartError.value = true
  }
}

async function add() {
  if (adding.value || saved.value || props.watchFull || props.watchLocked) return
  const stock = pick.value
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
  explaining.value = true
  status.value = '正在生成解读…'
  let content = ''
  try {
    const response = await fetch('/api/selection/explain', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      signal: AbortSignal.any([ctrl.signal, AbortSignal.timeout(100000)]),
      body: JSON.stringify({ runId: report.value.runId, code: pick.value.code }),
    })
    await readAnalysis(response, (event, text) => {
      if (ctrl.signal.aborted) return
      if (event === 'delta') content += text
      if (['status','failure','fallback'].includes(event)) status.value = text
    })
    if (ctrl.signal.aborted || !content) return
    status.value = ''
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) answer.value = content
    else typing = setInterval(() => {
      answer.value = content.slice(0, answer.value.length + 2)
      if (answer.value === content) clearInterval(typing)
    }, 30)
  } catch (e) {
    if (ctrl.signal.aborted) return
    if (e.message === 'expired') emit('expired')
    status.value = 'AI 解读暂时不可用，请稍后重试。'
  } finally { if (!ctrl.signal.aborted) explaining.value = false }
}
</script>

<template>
  <main class="wrap screening">
    <section v-if="preview" class="notice">登录后可按行业筛选股票，查看评分依据及风险。 <a href="#/login">去登录</a></section>
    <template v-else>
      <section class="overview-strip">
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
          <small>{{ report.date }} 收盘 · {{ report.strategy }}</small>
        </template>
        <span v-else-if="loading">正在加载行业数据…</span>
        <button type="button" aria-label="刷新榜单" :disabled="loading" @click="load"><RefreshCw :size="16" /></button>
      </section>
      <div v-if="problem || states[view?.state]" class="notice" role="status">
        {{ problem || states[view.state] }}
        <template v-if="view?.withheld">有效样本 {{ view.withheld.scored }} 只，覆盖率 {{ (view.withheld.coverage*100).toFixed(1) }}%。</template>
        <b v-if="report">以下为历史榜单，截止 {{ report.date }}。</b>
        <button v-if="problem || view?.state !== 'GENERATING'" @click="load">重试</button>
      </div>
      <div v-if="report" class="screen-grid">
        <section class="candidates">
          <div class="between"><h3>行业候选</h3><small>评分 ≥ 7.0 · 最多 5 只</small></div>
          <div class="pick columns"><span>排名</span><span>名称</span><span>超额(百分点)</span><span>评分</span></div>
          <button class="pick" v-for="s in report.candidates" :key="s.code" :aria-pressed="pick?.code === s.code" @click="pick !== s && choose(s)">
            <span>{{ s.rank }}</span>
            <b>
              <span class="stock-name" :title="s.name">
                <span class="name-text">{{ s.name }}</span><BoardBadge :code="s.code" />
              </span>
              <small>{{ s.code }}</small>
            </b>
            <span :class="tone(s.score.metrics.relative20)">{{ signed(s.score.metrics.relative20) }}</span>
            <strong>{{ s.score.raw.toFixed(1) }}</strong>
            <small>{{ brief(s.score) }}</small>
          </button>
          <p v-if="!pick">本期没有同时满足评分和风险条件的股票。</p>
          <details v-if="report.filtered.length" class="filtered">
            <summary>风险观察 · {{ report.filtered.length }} 只触发过滤</summary>
            <p v-for="s in report.filtered" :key="s.code">
              <b class="stock-name">{{ s.name }}<BoardBadge :code="s.code" /></b>　{{ s.score.raw.toFixed(1) }} 分
              <br>{{ s.score.exclusions.join('，') }}
            </p>
          </details>
        </section>
        <section v-if="pick" class="sheet">
          <div class="between">
            <h2>{{ pick.name }} <small>{{ pick.code }}</small>
              <BoardBadge :code="pick.code" full />
              <span class="sector-label" :title="'所属行业 · ' + report.name">{{ report.name }}</span>
              <small>行业第 {{ pick.rank }} / {{ report.scored }}</small>
            </h2>
            <div class="pick-actions">
              <button :disabled="adding || saved || watchFull || watchLocked" @click="add">
                <component :is="saved ? Star : Plus" :size="16" />{{ saved ? '已自选' : adding ? '添加中' : watchFull ? '自选已满' : '加入自选' }}
              </button>
              <button @click="emit('analyze', { code: pick.code, name: pick.name, industry: report.name })">个股分析</button>
            </div>
          </div>
          <p v-if="watchError || addError">{{ watchError || '加入失败，请稍后重试。' }} <button @click="emit('retry-watch')">同步自选</button></p>
          <div class="visual">
            <div class="plot">
              <h3>日 K　<small>前复权 · 近 60 个交易日</small></h3>
              <Chart v-if="rows.length" :rows="rows" :stock="{name:pick.name, change:rows.at(-1).candle[1]-rows.at(-2).candle[1]}" :dark="dark" :period="1" :selection="true" />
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
          <div class="notes"><h3>入选依据与风险</h3>
            <p><b>入选依据</b>{{ score.reasons.join('。') }}。</p>
            <p><b>风险提示</b>{{ score.risks.join('。') }}。</p>
            <p><b>失效条件</b>{{ score.invalidation.join('。') }}。</p>
          </div>
          <div class="interpret" aria-live="polite">
            <div class="between"><b><Sparkles :size="17"/> AI 解读</b><button v-if="!answer && !explaining" @click="explain">{{ status ? '重新获取' : '查看解读' }}</button></div>
            <p>{{ answer || status || '点击后将股票代码、评分及行情指标发送给第三方 AI 服务。' }}</p>
          </div>
        </section>
      </div>
      <footer>内部研究 · 评分表示技术条件匹配程度，不代表上涨概率。证券状态未独立核验，未覆盖财报、公告及盘中风险。AI 内容仅供参考。</footer>
    </template>
  </main>
</template>
<style scoped>
.screening { font-size: 14px; line-height: 1.65 }
.screening h3 { font-size: 17px }
.screening button, summary, a { color: var(--blue); cursor: pointer }
.screening button:disabled { opacity: .65; cursor: default }
.screening button:focus-visible, summary:focus-visible { outline: 2px solid var(--blue); outline-offset: -2px }
.overview-strip, .between, .pick-actions, .pick-actions button, .interpret b { display: flex; align-items: center; gap: 10px }
.overview-strip, .between { flex-wrap: wrap; justify-content: space-between }
.overview-strip { padding: 15px 20px; color: var(--muted); margin-bottom: 18px }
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
  .screen-grid { grid-template-columns: minmax(0,1fr) }
  .overview-strip { padding: 14px; font-size: 13px }
  .pick { grid-template-columns: 32px minmax(0,1fr) 82px 42px; padding: 11px 13px }
  .pick b { font-size: 14px }
  .pick strong { font-size: 17px }
  .pick small { font-size: 12px }
  .candidates .between { padding: 14px }
}
</style>
