<script setup lang="ts">
import type { ScreenStock } from './types/ui'
import type { Valuation } from './types/market'
import { computed } from 'vue'
import { color, formatTurnover, formatVolume, price } from './market'
import { amplitude, timestamp } from './quotes'

const props = defineProps<{ stock: ScreenStock; valuation: Valuation|null }>()
const metrics = computed(() => {
  const s = props.stock
  const range = amplitude(s)
  const trend = (v?: number | null) => v != null && Number.isFinite(v) && s.prevPrice != null && s.prevPrice > 0 ? color({ change: v - s.prevPrice }) : ''
  const valuedAt = props.valuation?.timestamp ? ' · 估值时间 ' + timestamp(props.valuation.timestamp) : ''
  return [
    ['今开', price(s.open), trend(s.open)],
    ['最高', price(s.high), trend(s.high)],
    ['成交量', formatVolume(s.volume)],
    ['涨跌额', (s.delta! > 0 ? '+' : '') + price(s.delta), color(s)],
    ['市盈率', price(props.valuation?.peTtm), '', 'TTM', '滚动市盈率' + valuedAt],
    ['昨收', price(s.prevPrice)],
    ['最低', price(s.low), trend(s.low)],
    ['成交额', formatTurnover(s.turnover)],
    ['振幅', range == null ? '—' : range.toFixed(2) + '%'],
    ['市净率', price(props.valuation?.pbMrq), '', 'MRQ', '最近一期市净率' + valuedAt],
  ]
})
</script>

<template>
  <dl class="quote-facts" aria-label="个股行情快照与估值">
    <div v-for="[name, value, tone, basis, hint] in metrics" :key="name" :title="hint">
      <dt>{{ name }}<small v-if="basis">{{ basis }}</small></dt>
      <dd :class="tone">{{ value }}</dd>
    </div>
  </dl>
</template>

<style scoped>
.quote-facts {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  margin: 15px 0 0;
  padding: 0 0 14px;
  gap: 9px clamp(12px, 3cqw, 42px);
  border-bottom: 1px solid var(--border);
  font-size: 13px;
}
.quote-facts div { display: flex; align-items: baseline; justify-content: space-between; gap: 4px }
dt { color: var(--muted); white-space: nowrap }
.quote-facts small { margin-left: 3px; font-size: 10px }
dd { margin: 0; font-weight: 600; white-space: nowrap }
@container details (max-width: 790px) {
  .quote-facts { gap: 9px 6px; font-size: 12px }
  .quote-facts div { flex-direction: column }
}
@container details (max-width: 475px) {
  .quote-facts { grid-template: repeat(5, auto) / 1fr 1fr; grid-auto-flow: column; gap: 7px 16px }
  .quote-facts div { flex-direction: row }
}
</style>
