<script setup lang="ts">
import type { ValidationSummary, ValidationDetail, ValidationRoutes, ValidationMetrics } from './types/validation'
type HistoryRow = ReturnType<typeof historyRows>[number]
import { computed, defineAsyncComponent, onUnmounted, ref, watch } from 'vue'
import { RefreshCw, ChevronRight, ChevronLeft, CalendarDays, ChartNoAxesCombined } from 'lucide-vue-next'
import IndustryPicker from './IndustryPicker.vue'
import AnalysisIllustration from './AnalysisIllustration.vue'
import { bands, curve, dateRange, historyRows, mean, pairedRows, pct } from './validation'

const Chart = defineAsyncComponent(() => import('./ValidationChart.vue'))
const props = defineProps({ preview: Boolean, dark: Boolean })
const emit = defineEmits(['expired'])
const board = ref(''), horizon = ref(20), days = ref(90)
const summary = ref<ValidationSummary|null>(null), names = ref<Record<string,string>>({}), error = ref(false), loading = ref(false)
const trend = ref('gain'), bandKey = ref<keyof ValidationMetrics>('meanReturn'), sort = ref<"diff"|"a"|"b">('diff')
const page = ref(1), selected = ref<HistoryRow|null>(null), detail = ref<ValidationDetail|null>(null), detailError = ref(false)
const range = ref(dateRange(days.value))
const rows = computed(() => summary.value ? historyRows(summary.value) : [])
const stats = computed(() => summary.value?.comparison)
const options = computed<[string,string][]>(() => {
  const codes = new Set([...Object.keys(names.value), ...rows.value.map(r => r.board), board.value].filter(Boolean))
  return [['','全部行业'], ...[...codes].map<[string,string]>(c => [c, names.value[c] || c]).sort((a,b) => a[1].localeCompare(b[1],'zh-CN'))]
})
const points = computed(() => curve(summary.value!.batches,trend.value))
const sectors = computed(() => pairedRows(summary.value!.batches,'board').sort((x,y) => y[sort.value] - x[sort.value]))
const distribution = computed(() => bands.map(key => {
  const a = stats.value!.groups['v1/'+key], b = stats.value!.groups['v2/'+key]
  return { id: key === 'below5' ? '<5' : key, a: a?.[bandKey.value] ?? null, b: b?.[bandKey.value] ?? null,
    countA: a?.samples, countB: b?.samples }
}))
const totalPages = computed(() => Math.ceil(rows.value.length/8))
const candidates = computed(() => detail.value?.batch.stocks.filter(s => s.v1 || s.v2)
  .sort((a,b) => Number(b.v2)-Number(a.v2) || (b.v2 ? b.combined!-a.combined! : b.technical-a.technical))
  .map(stock => ({ stock, outcome: detail.value?.window?.results[stock.code] })) || [])
const metrics: [keyof ValidationMetrics, string][] = [
  ['meanReturn','平均收益'], ['meanIndustryExcess','行业超额'], ['meanIndexExcess','沪深300 超额'],
  ['meanDrawdown','平均最大回撤'], ['positiveRate','正收益比例'], ['beatIndustryRate','跑赢行业'], ['beatIndexRate','跑赢沪深300'],
]
const trendOptions: [string,string][] = [['gain','区间收益'],['compound','累计收益'],['drawdown','最大回撤']]
const notes: Record<string,string> = {
  gain:'按信号日比较两榜的平均收益，各行业等权。',
  compound:'从首个可比信号开始复投。两榜均退出后再取下一批，横轴为退出日，未计交易费用。',
  drawdown:'每个信号日的平均最大回撤，数值越低，持有期内的回落越小。',
}
const gaps: Record<string,string> = { WAIT_ENTRY_OR_EXIT:'等待交易窗口', ENTRY_GAP:'缺入场价', PRICE_GAP:'行情不完整', BENCHMARK_GAP:'缺基准行情' }
const tone = (n: number | null) => n! > 0 ? 'up' : n! < 0 ? 'down' : ''
const pp = (n: number) => pct(n).replace('%','')
const metricText = (key: string,n: number) => key.endsWith('Excess') ? pp(n) : pct(n,key === 'meanReturn')
const status = (row: HistoryRow) => !row.totals ? '待结算' : row.paired ? '已配对' : row.mode !== 'COMBINED' ? '仅技术榜'
  : !row.v1Count || !row.v2Count ? '候选不足' : '待核验'

async function read<P extends keyof ValidationRoutes>(path: P, ctrl: AbortController): Promise<ValidationRoutes[P]> {
  const res = await fetch('/api/selection/' + path, { cache:'no-store', signal:AbortSignal.any([ctrl.signal,AbortSignal.timeout(16000)]) })
  const body = await res.json().catch(() => null)
  if (body?.code === 40100 || res.status === 401) emit('expired')
  if (!res.ok || body?.code !== 0 || !body.data) throw new Error('unavailable')
  return body.data
}
let listing: AbortController | undefined, single: AbortController | undefined
const catalog = new AbortController()
if (!props.preview) read('boards',catalog).then(data => { names.value = data }).catch(() => {})
function closeDetail() {
  single?.abort()
  selected.value = detail.value = null
  detailError.value = false
}
async function load() {
  if (props.preview) return
  listing?.abort()
  closeDetail()
  const ctrl = listing = new AbortController()
  page.value = 1
  loading.value = true
  error.value = false
  summary.value = null
  range.value = dateRange(days.value)
  const query = new URLSearchParams({ ...range.value, horizon:String(horizon.value), board:board.value })
  try {
    const data = await read(`validation/statistics?${query}`,ctrl)
    if (!ctrl.signal.aborted) summary.value = data
  } catch {
    if (!ctrl.signal.aborted) error.value = true
  } finally { if (!ctrl.signal.aborted) loading.value = false }
}
async function expand(row: HistoryRow) {
  const toggling = selected.value === row && !detailError.value
  closeDetail()
  if (toggling) return
  selected.value = row
  const ctrl = single = new AbortController()
  try {
    const data = await read(`validation/batches/${row.board}/${row.day}?horizon=${horizon.value}`,ctrl)
    if (!ctrl.signal.aborted) detail.value = data
  } catch { if (!ctrl.signal.aborted) detailError.value = true }
}
watch([board,horizon,days],load,{ immediate:true })
watch(page,closeDetail)
onUnmounted(() => { listing?.abort(); single?.abort(); catalog.abort() })
</script>

<template>
  <main class="wrap validation">
    <section v-if="preview" class="blank">登录后可查看技术榜和综合榜的历史表现。 <a href="#/login">去登录</a></section>
    <template v-else>
      <section class="toolbar line">
        <IndustryPicker v-model="board" :boards="options" />
        <label><CalendarDays :size="16"/> 信号区间
          <select v-model="days" aria-label="信号区间"><option v-for="n in [30,90,180,365]" :key="n" :value="n">近 {{ n }} 天</option></select>
        </label>
        <div class="period line">观察周期
          <div class="segmented" role="group" aria-label="观察周期">
            <button v-for="n in [1,5,10,20,60]" :key="n" :aria-pressed="horizon===n" @click="horizon=n">{{ n }} 日</button>
          </div>
        </div>
        <button class="refresh" :disabled="loading" @click="load"><RefreshCw :size="15" /> 刷新</button>
      </section>
      <section v-if="loading || error || !rows.length" class="blank" role="status">
        <template v-if="loading">正在读取验证记录…</template>
        <template v-else-if="error">暂时无法加载验证数据。<button @click="load">重新加载</button></template>
        <template v-else>
          <AnalysisIllustration />
          <h2>所选区间暂无选股记录</h2>
          <p>{{ range.from }} 至 {{ range.to }} · {{ names[board] || board || '全部行业' }}</p>
          <p>交易日收盘后，系统会保存跟踪行业的候选名单。下一交易日收盘后可查看首期表现。</p>
          <button v-if="board || days !== 365" @click="board=''; days=365">查看全部行业近一年记录</button>
        </template>
      </section>
      <template v-else-if="stats">
        <div class="line spread title">
          <h2>双榜表现 <small>{{ range.from }} 至 {{ range.to }}</small></h2>
          <small>已配对 {{ stats.pairedBatches }} / {{ rows.length }} 批&#x3000;待结算 {{ rows.length-stats.batches }} 批&#x3000;缺失 {{ stats.missing }} 个样本</small>
        </div>
        <div v-if="stats.pairedBatches" class="grid">
          <section>
            <div class="line spread">
              <div class="keys line"><b>技术榜</b><b>综合榜</b></div>
              <div class="segmented"><button v-for="[key,label] in trendOptions" :key="key" :aria-pressed="trend===key" @click="trend=key">{{ label }}</button></div>
            </div>
            <Chart v-if="points.length" :rows="points" :dark="dark" :unit="trend" />
            <p v-else class="blank">部分旧批次缺少退出日期，无法计算累计收益。</p>
            <small>{{ notes[trend] }}</small>
          </section>
          <section class="metrics">
            <div class="line spread"><h3>配对比较</h3><small>差值单位为百分点</small></div>
            <table>
              <thead><tr><th>指标</th><th class="blue">技术榜</th><th class="purple">综合榜</th><th>综合 − 技术</th></tr></thead>
              <tbody>
                <tr v-for="[key,label] in metrics" :key="key">
                  <td>{{ label }}</td><td>{{ metricText(key,stats.pairedV1![key]) }}</td><td>{{ metricText(key,stats.pairedV2![key]) }}</td>
                  <td :class="key==='meanDrawdown' ? '' : tone(stats.pairedV2![key]-stats.pairedV1![key])">{{ pp(stats.pairedV2![key]-stats.pairedV1![key]) }}</td>
                </tr>
              </tbody>
            </table>
            <small>行业与指数超额均为百分点。回撤越低越好。</small>
          </section>
        </div>
        <section v-else class="waiting line"><ChartNoAxesCombined :size="28" /><div>
          <h3>{{ stats.batches ? '暂时没有可配对的批次' : '候选已留档，等待结算' }}</h3>
          <p>两榜均有候选，且候选的 {{ horizon }} 个交易日行情完整后，才纳入双榜比较。下方可展开查看各批次。</p>
        </div></section>
        <div v-if="stats.batches" class="grid">
          <section>
            <div class="line spread"><h3>评分分组</h3><div class="segmented">
              <button v-for="k in ['meanReturn','positiveRate'] as const" :key="k" :aria-pressed="bandKey===k" @click="bandKey=k">{{ k==='meanReturn'?'平均收益':'正收益比例' }}</button>
            </div></div>
            <div class="keys line"><b>技术榜</b><b>综合榜</b></div>
            <Chart v-if="distribution.some(r => r.a!=null || r.b!=null)" bars :rows="distribution" :dark="dark" :unit="bandKey==='positiveRate'?'rate':'gain'" />
            <p v-else class="blank">暂未取得有效样本</p>
            <small>含未入选的有效评分样本。分组含下限，最高组包含 10 分。</small>
          </section>
          <section v-if="!board" class="industries">
            <div class="line spread"><h3>行业表现</h3>
              <select v-model="sort" aria-label="行业排序"><option value="diff">按收益差排序</option><option value="b">按综合榜排序</option><option value="a">按技术榜排序</option></select>
            </div>
            <div class="scroll" v-if="sectors.length">
              <table><thead><tr><th>行业</th><th>配对批次</th><th>技术榜</th><th>综合榜</th><th>差值</th></tr></thead>
                <tbody><tr v-for="s in sectors" :key="s.id">
                  <td><button @click="board=s.id">{{ names[s.id] || s.id }}</button></td><td>{{ s.count }}</td>
                  <td>{{ pct(s.a) }}</td><td>{{ pct(s.b) }}</td><td :class="tone(s.diff)">{{ pp(s.diff) }}</td>
                </tr></tbody>
              </table>
            </div>
            <p v-else class="blank">暂无可比较的行业</p>
            <small>点击行业查看详情。差值为综合榜减技术榜的平均收益，单位为百分点。</small>
          </section>
          <section v-else>
            <h3>候选表现</h3>
            <table><thead><tr><th>样本范围</th><th>次数</th><th>平均收益</th><th>正收益比例</th></tr></thead>
              <tbody><tr v-for="[key,name] in [['v1','技术榜'],['v2','综合榜'],['onlyV1','仅技术榜入选'],['onlyV2','仅综合榜入选']] as const" :key="key">
                <td>{{ name }}</td><td>{{ stats.groups[key]?.samples ?? '—' }}</td><td>{{ pct(stats.groups[key]?.meanReturn) }}</td><td>{{ pct(stats.groups[key]?.positiveRate,false) }}</td>
              </tr></tbody>
            </table>
            <small>按已核验候选等权统计。独有候选仅取自已配对批次。</small>
          </section>
        </div>
        <section class="history">
          <div class="line spread"><h3>选股记录 <small>共 {{ rows.length }} 批</small></h3>
            <div class="pager line"><button :disabled="page===1" aria-label="上一页" @click="page--"><ChevronLeft :size="17"/></button>
              {{ page }} / {{ totalPages }}<button :disabled="page===totalPages" aria-label="下一页" @click="page++"><ChevronRight :size="17"/></button>
            </div>
          </div>
          <div class="entry columns"><span>信号日</span><span>行业</span><span>技术榜收益</span><span>综合榜收益</span><span>状态</span></div>
          <template v-for="r in rows.slice((page-1)*8,page*8)" :key="r.day+r.board">
            <button class="entry" :aria-expanded="selected===r" @click="expand(r)">
              <span>{{ r.day }}</span><b>{{ names[r.board] || r.board }}</b>
              <span>{{ pct(mean(r.totals?.v1,'gain')) }}</span><span>{{ pct(mean(r.totals?.v2,'gain')) }}</span>
              <span :class="{blue:r.paired}">{{ status(r) }}</span><ChevronRight :size="16"/>
            </button>
            <div v-if="selected===r" class="detail">
              <button v-if="detailError" @click="expand(r)">详情加载失败，点击重试</button>
              <span v-else-if="!detail">正在读取候选…</span>
              <template v-else>
                <small>{{ detail.batch.name }} · {{ horizon }} 日表现&#x3000;超额单位为百分点&#x3000;{{ detail.window ? '核验于 '+detail.window.checkedDay : '尚未结算' }}</small>
                <small class="versions">{{ [detail.batch.technicalVersion,detail.batch.combinedVersion].filter(Boolean).join(' / ') }}</small>
                <div class="scroll" v-if="candidates.length">
                  <table><thead><tr><th>股票</th><th>入选榜单</th><th>技术分</th><th>综合分</th><th>观察区间</th><th>收益</th><th>行业超额</th><th>沪深300 超额</th><th>最大回撤</th></tr></thead>
                    <tbody><tr v-for="{ stock: s, outcome: o } in candidates" :key="s.code">
                      <td><b>{{ s.name }}</b> <small>{{ s.code }}</small></td><td>{{ s.v1 && s.v2 ? '双榜' : s.v2 ? '综合榜' : '技术榜' }}</td>
                      <td data-label="技术分">{{ s.technical.toFixed(2) }}</td><td data-label="综合分">{{ s.combined?.toFixed(2) ?? '—' }}</td>
                      <template v-if="o"><td>{{ o.entry }} 至 {{ o.exit }}</td><td data-label="收益" :class="tone(o.gain)">{{ pct(o.gain) }}</td>
                        <td data-label="行业超额">{{ pp(o.industryExcess) }}</td><td data-label="沪深300 超额">{{ pp(o.indexExcess) }}</td><td data-label="最大回撤">{{ pct(o.drawdown,false) }}</td>
                      </template>
                      <td v-else colspan="5">{{ gaps[detail.window?.pending[s.code] ?? ''] || '待结算' }}</td>
                    </tr></tbody>
                  </table>
                </div>
                <p v-else>本批次没有符合条件的候选。</p>
              </template>
            </div>
          </template>
        </section>
      </template>
      <footer>按信号日筛选，下一可交易日开盘模拟入场。配对统计按行业和信号日等权，历史表现不代表未来收益。</footer>
    </template>
  </main>
</template>
<style scoped>
.validation { font-size:14px; line-height:1.6; color:var(--ink) }
.validation section { padding:20px 22px }
.line, label, .refresh, .pager button { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.spread { justify-content:space-between }
.validation h3 { font-size:17px; gap:10px }
.toolbar { gap:18px; color:var(--muted); margin-bottom:20px }
.refresh { margin-left:auto; gap:5px }
select { font:inherit; padding:7px 9px; color:var(--ink); background:var(--paper); border:1px solid var(--border); border-radius:8px }
.validation button { color:var(--blue) }
.validation button:disabled { opacity:.4 }
.validation :is(button,select):focus-visible { outline:2px solid var(--blue); outline-offset:2px }
.segmented { display:flex; background:var(--paper); padding:3px; border-radius:9px }
.segmented button { padding:5px 12px; border-radius:6px; color:var(--muted); font-size:13px }
.segmented button[aria-pressed=true] { background:var(--surface); color:var(--blue); box-shadow:0 2px 6px #101f3912; font-weight:600 }
.grid { display:grid; grid-template-columns:minmax(0,1.3fr) minmax(420px,1fr); gap:18px; margin:15px 0 18px }
.keys { gap:18px; font-size:13px }
.keys b { display:flex; gap:7px; align-items:center; font-weight:500 }
.keys b::before { content:''; width:16px; border-top:3px dashed var(--blue) }
.keys b+b::before { border-top:3px solid var(--ma10) }
section > .keys { margin-top:10px }
section > small { display:block; margin-top:12px }
.scroll { overflow:auto; max-height:292px }
table { width:100%; border-collapse:collapse; margin-top:14px; font-size:13px; white-space:nowrap }
th,td { text-align:right; padding:9px 8px; border-bottom:1px solid var(--border) }
th { background:var(--paper); color:var(--muted); font-weight:500; position:sticky; top:0 }
:is(th,td):first-child { text-align:left }
.metrics td:nth-child(3),.metrics tr:first-child td { font-weight:600 }
.blue { color:var(--blue) }
.purple { color:var(--ma10) }
.waiting { gap:16px; color:var(--blue); margin:15px 0 }
.waiting div { flex:1; min-width:200px }
.waiting p,.detail,.validation footer,.blank { color:var(--muted) }
.waiting p { margin:5px 0 0 }
.validation .blank { text-align:center; padding:54px 16px }
.blank h2 { justify-content:center; color:var(--ink); margin:12px 0 }
.blank p { margin:6px 0 }
.blank button { margin-top:14px; background:var(--soft); padding:8px 16px; border-radius:8px }
.blank :deep(svg) { width:min(340px,90%); color:var(--blue) }
.validation footer { margin:18px auto 0; font-size:13px; text-align:center }
.pager { color:var(--muted); font-size:13px }
.pager button { padding:6px }
.validation .entry { display:grid; grid-template-columns:1fr 1.5fr 1fr 1fr 1fr 16px; gap:10px; width:100%; align-items:center; padding:13px 14px; text-align:right; color:var(--ink); border-bottom:1px solid var(--border) }
.entry :nth-child(-n+2) { text-align:left }
.entry svg { color:var(--muted) }
.entry[aria-expanded=true] svg { transform:rotate(90deg) }
.entry:hover,.entry[aria-expanded=true] { background:var(--soft) }
.validation .columns { margin-top:12px; background:var(--paper); color:var(--muted); font-size:13px; padding-block:8px }
.detail { padding:14px; border-bottom:1px solid var(--border) }
.versions { display:block; margin-top:3px }
.detail td { color:var(--ink) }
.detail td.up { color:var(--up) }
.detail td.down { color:var(--down) }
@media(max-width:1020px) {
  .grid { grid-template-columns:minmax(0,1fr) }
  .toolbar { gap:12px }
  .period { order:3; width:100% }
}
@media(max-width:650px) {
  .validation section { padding:14px 12px }
  .segmented button { padding:6px 8px; font-size:12px }
  .toolbar,.period { font-size:13px; gap:6px }
  .validation .entry { grid-template-columns:1.1fr 1fr 1fr 1fr 14px; font-size:12px; gap:5px; padding:10px 3px }
  .entry :nth-child(5) { display:none }
  .entry:not(.columns) :nth-child(5) { display:block; grid-column:1/3; grid-row:2; text-align:left; font-size:11px }
  .validation .columns { font-size:11px }
  .entry span { white-space:nowrap }
  .validation h3 { font-size:16px }
  table { font-size:12px }
  td,th { padding:8px 3px }
  .detail { padding:12px 2px }
  .detail .scroll { max-height:none }
  .detail table,.detail tbody { display:block }
  .detail thead { display:none }
  .detail tr { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); padding:12px 8px; background:var(--paper); gap:6px; border-radius:8px; margin-top:8px }
  .detail td { text-align:left; border:none; padding:1px }
  .detail td:first-child { grid-column:span 2; font-size:14px; white-space:normal }
  .detail td:nth-child(2) { color:var(--blue); text-align:right }
  .detail td[data-label]::before { content:attr(data-label); display:block; font-size:11px; color:var(--muted) }
  .detail td:nth-child(5) { grid-column:1/-1; grid-row:2; color:var(--muted) }
  .metrics { overflow:auto }
}
@media(max-width:360px) {
  .validation .entry { grid-template-columns:1.15fr 1fr .9fr .9fr 10px; gap:3px; font-size:11px }
  .period { width:100%; justify-content:space-between }
  .segmented button { padding:6px }
}
</style>
