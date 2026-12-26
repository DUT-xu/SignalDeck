<script setup lang="ts">
import type { FinancialRow } from './types/selection'
import { computed } from 'vue'

const props = defineProps<{row: FinancialRow; period: string; medians: Record<string,number>}>()
const periodName = computed(() => {
  const [year, q] = props.period.split('-')
  return year + ' 年' + ['', '一季报', '半年报', '三季报', '年报'][Number(q)]
})
const fields = [
  ['revenue', '营收同比', .4], ['profit', '归母净利润同比', .5],
  ['roe', '扣非加权 ROE', .7], ['cash', '经营现金流 / 净利润', .6], ['debt', '资产负债率', .3],
] as const
function format(value: number | null | undefined, key: string) {
  if (value == null) return '—'
  return value.toFixed(2) + (key === 'cash' ? ' 倍' : '%')
}
// 排位条与后端实际得分共用口径。负债率已经反向计分。
const rows = computed(() => fields.map(([key,label,max]) => {
  const value = props.row.facts[key === 'cash' ? 'cashRatio' : key]
  return { key, label, max, value, points: props.row.parts[key], median: props.medians[key] }
}))
</script>

<template>
  <div class="financial">
    <div class="heading">
      <h3>财报与同行对比</h3>
      <small>{{ periodName }}&#x3000;披露于 {{ row.facts.disclosure }}</small>
    </div>
    <table>
      <thead><tr><th>财务指标</th><th>本公司</th><th>行业中位数</th><th>同行得分</th></tr></thead>
      <tbody>
        <tr v-for="item in rows" :key="item.key">
          <th scope="row" :title="item.label"><span class="long">{{ item.label }}</span><span class="short">{{ ({ profit:'归母利润同比', cash:'现金流比值', roe:'扣非 ROE' } as Record<string, string>)[item.key] || item.label }}</span></th>
          <td><b>{{ format(item.value,item.key) }}</b></td>
          <td>{{ format(item.median,item.key) }}</td>
          <td><div class="points">
            <span><i :style="{width:item.points / item.max * 100 + '%'}"></i></span>
            <b>{{ item.points.toFixed(2) }}</b> / {{ item.max.toFixed(1) }}
          </div></td>
        </tr>
      </tbody>
    </table>
    <p v-if="row.facts.notes.length" class="warning">{{ row.facts.notes.join('，') }}。</p>
    <p>按同行业可比样本计分，负债率越低得分越高。不可比项显示为「—」，该项不加分。</p>
  </div>
</template>

<style scoped>
.financial { border-top: 1px solid var(--border); padding: 18px 0; color: var(--muted); font-size: 13px }
.heading { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 5px; margin-bottom: 12px }
.heading h3, tbody th, td b { color: var(--ink) }
table { width: 100%; border-collapse: collapse; table-layout: fixed }
th,td { text-align: right; padding: 9px 8px; font-weight: 400 }
th:first-child { text-align: left; width: 26% }
th:last-child { width: 32% }
thead { background: var(--paper) }
tbody tr { border-bottom: 1px solid var(--border) }
.points { display: flex; align-items: center; gap: 5px; justify-content: end; white-space: nowrap }
.points span { flex: 1; max-width: 110px; background: var(--border); margin-right: 7px }
.points i,.points span { height: 6px; display: block; border-radius: 5px }
.points i { background: var(--ma10) }
.points b { color: var(--ma10) }
.financial p { margin: 10px 0 0; font-size: 12px }
.warning { color: var(--warning) }
.short { display: none }
@container (max-width: 510px) {
  .long { display: none }
  .short { display: inline }
  th:first-child { width: 28% }
  table { font-size: 12px }
  th,td { padding: 9px 1px }
  th:last-child { width: 25% }
  .points { gap: 2px }
  .points span { display: none }
}
</style>
