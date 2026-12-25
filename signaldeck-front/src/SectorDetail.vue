<script setup lang="ts">
import type { SectorQuery, SectorItem, SectorBoard, CandleRow } from './types/ui'
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
import { X } from 'lucide-vue-next'
import { marketApi } from './api'
import { color, formatTurnover, formatVolume, pct, price, series } from './market'
import { barQuery, candles, timestamp } from './quotes'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const props = defineProps<{item: SectorItem; tag: SectorQuery["tag"]; preview: boolean; dark: boolean; board: SectorBoard|null; boardError: boolean}>()
const emit = defineEmits(['close', 'expired', 'selection'])
const dialog = ref<HTMLDialogElement>()
const period = ref(1)
const periods = ['日K', '周K', '月K']
const quote = ref(props.item)
const rows = ref<CandleRow[]>([])
const quoteError = ref(false)
const historyStatus = ref('loading')
const hasPrice = computed(() => Number.isFinite(quote.value.price))
let detailRequest: AbortController | null | undefined, historyRequest: AbortController | null | undefined, lastHistory = 0

// 保留点击时的板块代码。后台刷新导致排名变化时，详情不会跟着列表行号切换。
async function refreshDetail() {
  if (props.preview || detailRequest) return
  const code = props.item.code
  const controller = new AbortController()
  detailRequest = controller
  try {
    const data = await marketApi('sectors/detail', { tag: props.tag, code }, controller.signal)
    if (controller.signal.aborted) return
    if (data.thscode !== code) throw new Error('unexpected sector')
    quote.value = {
      code, name: data.name || props.item.name, price: data.lastPrice, change: data.changePct,
      previousClose: data.prevPrice,
      turnover: data.turnover, volume: data.volume, time: data.snapshotTime, stale: data.stale,
    }
    quoteError.value = false
  } catch (error) {
    if (controller.signal.aborted) return
    if ((error as Error).message === 'expired') return emit('expired')
    quoteError.value = true
  } finally {
    detailRequest = null
  }
}

async function loadBars(quiet = false) {
  historyRequest?.abort()
  if (props.preview) {
    rows.value = series(props.item as SectorItem & {price:number; change:number}, period.value)
    historyStatus.value = ''
    return
  }
  const params = barQuery(props.item.code, period.value)
  const controller = new AbortController()
  historyRequest = controller
  if (!quiet) {
    rows.value = []
    historyStatus.value = 'loading'
  }
  try {
    const data = await marketApi('bars', params, controller.signal)
    if (controller.signal.aborted) return
    rows.value = candles(data, params)
    historyStatus.value = ''
    lastHistory = Date.now()
  } catch (error) {
    if (controller.signal.aborted) return
    if ((error as Error).message === 'expired') return emit('expired')
    historyStatus.value = 'error'
  } finally {
    if (historyRequest === controller) historyRequest = null
  }
}

watch(period, () => loadBars())
watch(() => props.boardError, (failed) => {
  if (failed) quoteError.value = true
})
// 榜单更新时同步板块快照，历史线独立按五分钟间隔补查，后台刷新时保留原图。
watch(() => props.board, () => {
  refreshDetail()
  if (!historyRequest && Date.now() - lastHistory >= 300000) loadBars(true)
})
onMounted(() => {
  if (!dialog.value) return
  dialog.value.showModal()
  refreshDetail()
  loadBars()
})
onUnmounted(() => {
  detailRequest?.abort()
  historyRequest?.abort()
})
</script>

<template>
  <dialog ref="dialog" aria-labelledby="sector-title" @close="emit('close')" @click.self="dialog?.close()">
    <div class="detail prices">
      <div class="detail-title">
        <h2 id="sector-title">{{ quote.name }}
          <small>{{ tag === 'industry' ? '行业' : '概念' }} · {{ preview ? '模拟数据' : quote.code }}</small>
        </h2>
        <button aria-label="关闭板块详情" autofocus @click="dialog?.close()"><X :size="21" /></button>
      </div>
      <div class="detail-stats">
        <div :class="color(quote)">
          <small v-if="!hasPrice">昨收 </small>
          <strong>{{ price(hasPrice ? quote.price : quote.previousClose) }}</strong>
          {{ pct(quote) }}
        </div>
        <span v-if="hasPrice">成交额 <b>{{ formatTurnover(quote.turnover) }}</b></span>
        <span v-if="hasPrice">成交量 <b>{{ formatVolume(quote.volume) }}</b></span>
        <span v-if="hasPrice && Number.isFinite(quote.previousClose)">昨收 <b>{{ price(quote.previousClose) }}</b></span>
        <span v-if="!hasPrice">暂无最新报价</span>
        <button v-if="tag === 'industry' && !preview" style="color:var(--blue)" @click="emit('selection', item.code)">查看板块选股 →</button>
      </div>
      <div class="detail-tools">
        <b>板块走势</b>
        <div class="periods" role="group" aria-label="板块周期">
          <button v-for="(label, i) in periods" :key="label" :aria-pressed="period === i + 1"
            :class="{ active: period === i + 1 }" @click="period = i + 1">{{ label }}</button>
        </div>
      </div>
      <Chart :stock="quote" :period="period" :rows="rows" :preview="preview" :dark="dark">
        {{ historyStatus === 'loading' ? '正在加载板块走势…' : historyStatus === 'error' ? '暂时无法获取板块走势' : '该时间段暂无数据' }}
        <button v-if="historyStatus === 'error'" @click="loadBars()">重新加载</button>
      </Chart>
      <div v-if="!preview" class="chart-meta" role="status">
        <span v-if="quote.time">快照 {{ timestamp(quote.time) }}</span>
        <span v-if="rows.length">K 线截至 {{ rows.at(-1)!.label }}</span>
        <span v-if="rows.some(r => r.partial)">含未完成或缺失数据的周期</span>
        <button v-if="quoteError" class="stale" @click="refreshDetail">报价未更新，点击重试</button>
        <span v-else-if="quote.stale || (board?.stale && quote === item)" class="stale">缓存行情</span>
        <button v-if="historyStatus === 'error' && rows.length" class="stale" @click="loadBars(true)">走势未更新，点击重试</button>
      </div>
    </div>
  </dialog>
</template>

<style scoped>
dialog {
  width: min(1040px, 95vw); max-width: none; max-height: 94dvh; padding: 0;
  background: var(--surface); color: var(--ink); border-radius: 16px;
  border: 1px solid var(--border); box-shadow: 0 24px 90px #06163040;
  overscroll-behavior: contain;
}
dialog::backdrop { background: rgb(10 22 44 / 45%) }
:global(body:has(.sectors dialog[open])) { overflow: hidden }
.detail { padding: 16px clamp(12px, 2vw, 26px) 20px }
.detail-title, .detail-tools, .detail-stats { display: flex; align-items: center; gap: 10px }
.detail-title button { margin-left: auto; min-width: 36px; height: 36px; border-radius: 50%; background: var(--paper) }
.detail-stats { margin: 6px 0 18px; gap: 8px 22px; flex-wrap: wrap }
.detail-stats strong { font-size: 27px; margin-right: 6px; letter-spacing: -.6px }
.detail-stats span { color: var(--muted); font-size: 13px }
.detail-stats b { margin-left: 4px; font-weight: 500; color: var(--ink) }
.detail-tools { border-top: 1px solid var(--border); padding-top: 14px; justify-content: space-between }
.detail :deep(.chart) { height: clamp(270px, 44vh, 480px) }
@media (max-width: 600px) {
  .detail-title h2 { display: grid; gap: 3px; font-size: 17px }
  .detail-stats { gap: 7px 14px; margin-top: 12px }
  .detail-stats div { width: 100% }
  .detail-stats strong { font-size: 22px }
  .detail-stats span { font-size: 12px }
  .detail-tools { padding-top: 10px }
}
</style>
