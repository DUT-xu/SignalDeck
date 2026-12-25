<script setup lang="ts">
import type { AnalysisFacts, PeriodMetrics } from './types/analysis'
import type { Amount } from './types/ui'
import { computed, ref, useId } from 'vue'
import { Activity, ChartCandlestick, ChevronDown, TrendingUp } from 'lucide-vue-next'
import { color, formatTurnover, formatVolume, pct, price } from './market'

const props = defineProps<{facts:AnalysisFacts; industry?:string}>()
const panelId = useId()
const periods = ['日线', '周线', '月线'] as const
const active = ref('')
const snapshot = computed(() => typeof props.facts.未复权快照 === 'object' ? props.facts.未复权快照 : null)
function endDate(key: typeof periods[number]) {
  const period = props.facts[key]
  return typeof period === 'object' ? period?.截至 : undefined
}
const data = computed(() => props.facts[active.value as typeof periods[number]] as PeriodMetrics)
const unit = computed(() => active.value.slice(0, 1))
const windows = [5, 10, 20, 60]
const precision = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 4 })
const indicator = (n: Amount) => Number.isFinite(n) ? precision.format(n!) : '—'

const groups = computed(() => {
  const row = data.value
  function metric(label: string, key: string, format = indicator, tone = '') {
    const value = row[key] as Amount
    return { label, display: format(value), raw: value, tone }
  }
  return [
    { label: '行情与量能', icon: ChartCandlestick, items: [
      metric('开盘', '开', price), metric('收盘', '收', price),
      metric('最高', '高', price), metric('最低', '低', price),
      metric('成交量', '成交量股', formatVolume), metric('成交额', '成交额元', formatTurnover),
      metric('较前 5 ' + unit.value + '均量', '成交量相对前5期均量倍数', n => Number.isFinite(n) ? price(n) + ' 倍' : '—'),
      metric('有效 K 线', '有效根数', n => Number.isFinite(n) ? n + ' 根' : '—'),
    ] },
    { label: '涨跌幅与均线', icon: TrendingUp, items: [
      ...windows.map(n => {
        const key = '近' + n + '期涨跌幅%'
        return metric('近 ' + n + ' ' + unit.value, key, change => pct({ change }), color({ change: row[key] as Amount }))
      }),
      ...windows.map(n => metric('MA' + n, 'MA' + n)),
    ] },
    { label: '动能指标', icon: Activity, items: [
      metric('DIF', 'DIF'), metric('DEA', 'DEA'), metric('MACD 柱', 'MACD柱'),
      metric('RSI (14)', 'RSI14'), ...['K', 'D', 'J'].map(key => metric('KDJ · ' + key, key)),
    ] },
  ]
})

// 标记与上下界均来自同一周期的前复权数据。布林带可能被突破，不把越界的收盘价强行画在端点上。
const ranges = computed(() => {
  const row = data.value
  const close = row.收
  function range(label: string, low: unknown, high: unknown) {
    if (typeof low !== "number" || typeof high !== "number" || ![low, high].every(Number.isFinite) || low > high) return null
    const position = Number.isFinite(close) && high > low && close >= low && close <= high
      ? (close - low) / (high - low) * 100 : null
    return { label, low, high, position }
  }
  return [
    ...[20, 60].map(n => range('近 ' + n + ' ' + unit.value + '区间', row['近' + n + '期最低'], row['近' + n + '期最高'])),
    range('布林带区间', row.BOLL下轨, row.BOLL上轨),
  ].filter(r => r !== null)
})
</script>

<template>
  <div class="facts">
    <div class="meta">{{ facts.标的 }}
      <span v-if="industry" class="sector-label">所属行业 · {{ industry }}</span>
      · 前复权 · 已完成 K 线
    </div>
    <div class="switches" role="group" aria-label="查看分析指标">
      <button v-for="p in periods" :key="p" :disabled="!endDate(p)"
        :aria-expanded="active === p" :aria-controls="panelId"
        @click="active = active === p ? '' : p">
        {{ p }} <time>{{ endDate(p) || '暂无数据' }}</time>
        <ChevronDown v-if="endDate(p)" :size="15" aria-hidden="true" />
      </button>
    </div>
    <div :id="panelId" :hidden="!active">
      <template v-if="active">
        <div class="metrics">
          <div v-for="group in groups" :key="group.label" class="group">
            <h4><component :is="group.icon" :size="16" />{{ group.label }}</h4>
            <dl>
              <div v-for="m in group.items" :key="m.label">
                <dt>{{ m.label }}</dt>
                <dd :class="m.tone" :title="m.raw == null ? '暂无数据' : String(m.raw)">{{ m.display }}</dd>
              </div>
            </dl>
          </div>
        </div>
        <div v-if="ranges.length" class="ranges">
          <div v-for="r in ranges" :key="r.label">
            <div class="range-label">{{ r.label }} <span v-if="r.position != null">收盘</span></div>
            <div class="track"><i v-if="r.position != null" :style="{ left: r.position + '%' }" /></div>
            <div class="bounds"><span>{{ indicator(r.low) }}</span><span>{{ indicator(r.high) }}</span></div>
          </div>
        </div>
      </template>
    </div>
    <div v-if="snapshot?.时间" class="meta">
      未复权快照 {{ price(snapshot.最新价) }} 元 · {{ snapshot.时间.replace('T',' ') }} {{ snapshot.故障回退 ? '（缓存）' : '' }}
    </div>
  </div>
</template>

<style scoped>
.facts { container-type: inline-size; margin-top: 16px; font-variant-numeric: tabular-nums }
.meta { font-size: 13px; line-height: 1.6; color: var(--muted) }
.switches, .metrics, .ranges { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)) }
.switches { gap: 8px; margin: 10px 0 }
.switches button {
  display: flex; align-items: center; gap: 10px; padding: 11px 14px;
  background: var(--paper); border: 1px solid transparent; border-radius: 8px;
  font-size: 14px; font-weight: 600;
}
.switches time { color: var(--muted); font-weight: 400; font-size: 13px }
.switches svg { margin-left: auto; color: var(--muted) }
.switches button:disabled { cursor: default; color: var(--muted) }
.switches [aria-expanded=true] {
  color: var(--blue); background: var(--soft);
  border-color: color-mix(in srgb, var(--blue) 40%, transparent);
}
.switches [aria-expanded=true] svg { transform: rotate(180deg); color: inherit }
.metrics { padding: 12px 0 18px }
.group { padding: 0 clamp(12px, 2.4cqw, 28px); min-width: 0 }
.group + .group { border-left: 1px solid var(--border) }
h4 { display: flex; align-items: center; gap: 7px; margin: 0 0 10px; font-size: 14px }
h4 svg { color: var(--blue) }
dl { margin: 0 }
dl > div, .range-label, .bounds { display: flex; justify-content: space-between; gap: 6px; flex-wrap: wrap }
dl > div { align-items: center; padding: 6px 0; line-height: 18px }
dl > div:nth-child(5) { border-top: 1px solid var(--border); margin-top: 5px; padding-top: 11px }
dt, .range-label { font-size: 13px; color: var(--muted) }
dd { margin: 0 0 0 auto; font-size: 14px; font-weight: 600 }
.ranges {
  grid-template-columns: repeat(auto-fit, minmax(175px, 1fr)); gap: 16px 4cqw;
  background: var(--paper); padding: 14px 2.4cqw; border-radius: 9px; margin-bottom: 12px;
}
.range-label span { font-size: 12px }
.range-label span::before, .track i {
  content: ''; display: inline-block; background: var(--blue); width: 7px; height: 7px; border-radius: 50%;
}
.range-label span::before { margin: 0 5px 1px 0 }
.track { position: relative; height: 4px; border-radius: 4px; margin: 12px 4px 8px; background: var(--border) }
.track i { position: absolute; top: 50%; transform: translate(-50%, -50%); box-shadow: 0 0 0 2px var(--surface) }
.bounds { font-size: 12px; font-weight: 600 }
@container (max-width: 640px) {
  .metrics { grid-template-columns: 1fr; gap: 14px }
  .group { padding: 0 }
  .group + .group { border: 0; border-top: 1px solid var(--border); padding-top: 14px }
  dl { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 5cqw }
  dl > div:nth-child(5) { border: 0; padding-top: 6px; margin: 0 }
  .switches button { flex-wrap: wrap; gap: 5px; padding: 9px }
  .switches time { order: 1; width: 100%; text-align: left; font-size: 12px }
  .ranges { padding: 14px }
}
@container (max-width: 420px) {
  .switches { gap: 5px }
  .switches button { padding: 8px 5px; font-size: 13px }
  .switches time { font-size: clamp(10px, 3.9cqw, 12px) }
  dl > div { flex-direction: column; align-items: flex-start; gap: 4px }
  dd { margin: 0 }
}
</style>
