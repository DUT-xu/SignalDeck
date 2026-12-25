<script setup lang="ts">
import type { AnalysisFacts, PeriodMetrics } from './types/analysis'
import type { CandleRow } from './types/ui'
import { computed, defineAsyncComponent, nextTick, ref } from 'vue'
import { ChartCandlestick, ChevronDown, Lightbulb } from 'lucide-vue-next'
import { chartGuide, periods } from './analysisChart'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const props = defineProps<{series:Record<string,CandleRow<number>[]>; facts:AnalysisFacts; dark:boolean; focus:string}>()
const panel = ref<HTMLElement>()
const expanded = ref(true)
const period = ref(Object.keys(props.series)[0]!)
const rows = computed(() => props.series[period.value]!)
const metrics = computed(() => props.facts[period.value as keyof AnalysisFacts] as PeriodMetrics)
const overlay = ref(props.focus === 'levels' && rows.value.length >= 20 ? '区间' : 'MA')
const indicator = ref('VOL')
const guide = computed(() => chartGuide(metrics.value, overlay.value, indicator.value))
const stock = computed(() => ({
  name: props.facts.标的 + ' ' + period.value,
  change: rows.value.at(-1)!.candle[1] - rows.value.at(-2)!.candle[1],
}))

function select(name: string) {
  period.value = name
  if (overlay.value === '区间' && rows.value.length < 20) overlay.value = 'MA'
  expanded.value = true
}

// 正文只控制视图切换，不把模型生成的价格写入图表。
async function locate(name: string, chapter: string, text: string) {
  select(name)
  const volume = chapter === '量价与关键区间'
  const enough = rows.value.length >= 20
  overlay.value = enough && /BOLL|布林/.test(text) ? 'BOLL' : enough && volume ? '区间' : 'MA'
  indicator.value = volume ? 'VOL' : text.match(/MACD|KDJ|RSI/)?.[0] || 'VOL'
  await nextTick()
  panel.value?.focus({ preventScroll: true })
  panel.value?.scrollIntoView({ block: 'start', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
}
defineExpose({ locate })
</script>

<template>
  <figure ref="panel" tabindex="-1" aria-label="K 线图解">
    <figcaption>
      <button class="toggle" :aria-expanded="expanded" @click="expanded = !expanded">
        <ChartCandlestick :size="18" /> K 线图解
        <ChevronDown :size="15" :class="{ open: expanded }" />
      </button>
      <small>前复权 · 近 {{ Math.min(60, rows.length) }} 根</small>
      <div class="study-switch" role="group" aria-label="图解周期">
        <button v-for="p in periods" :key="p" :disabled="!series[p]"
          :aria-pressed="p === period" @click="select(p)">{{ p }}</button>
      </div>
    </figcaption>
    <div v-if="expanded" class="plot">
      <Chart :stock="stock" :period="periods.indexOf(period as typeof periods[number]) + 1" :rows="rows" :dark="dark" :detail="true"
        :analysis="true" v-model:overlay="overlay" v-model:indicator="indicator" />
      <div class="guide" aria-live="polite">
        <Lightbulb :size="17" />
        <div><b>{{ period }} · {{ metrics.截至 }}</b>{{ guide }}</div>
      </div>
    </div>
  </figure>
</template>

<style scoped>
figure { min-width: 0; margin: 20px 0 0; scroll-margin-top: 88px; outline: none }
figcaption, .toggle { display: flex; align-items: center; gap: 8px }
figcaption { flex-wrap: wrap; gap: 8px 12px }
.toggle { font-size: 17px; font-weight: 700; color: var(--ink) }
.toggle svg { color: var(--blue) }
.toggle .open { transform: rotate(180deg) }
small { font-size: 12px }
figcaption .study-switch { margin-left: auto }
figcaption .study-switch button { font-size: 13px; padding: 6px 12px }
.plot { container: details / inline-size }
.plot :deep(.chart) { height: clamp(255px, 38cqw, 350px); margin-top: 4px }
.plot :deep(.readout) { font-size: 13px; margin-top: 12px }
.guide {
  display: flex; align-items: flex-start; gap: 8px; padding: 11px 14px; margin-top: 12px;
  background: var(--paper); color: var(--ink); border-radius: 8px; font-size: 14px; line-height: 1.75;
}
.guide svg { flex: none; margin-top: 4px; color: var(--blue) }
.guide div { text-wrap: pretty; overflow-wrap: normal }
.guide b { color: var(--blue); margin-right: 12px; white-space: nowrap; font-size: 13px }
@container (max-width: 460px) {
  figure { scroll-margin-top: 124px }
  small { display: block; order: 3; flex-basis: 100% }
  .toggle { font-size: 15px; gap: 4px }
  figcaption .study-switch button { font-size: 12px; padding: 6px 8px }
  .guide { font-size: 13px; padding: 10px }
  .guide b { display: block }
  .plot :deep(.readout) { font-size: 11px }
}
</style>
