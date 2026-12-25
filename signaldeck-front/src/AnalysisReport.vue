<script setup lang="ts">
import type { AnalysisFacts as Facts, AnalysisEvents } from './types/analysis'
import type { CandleRow } from './types/ui'
import type { Component } from 'vue'
import { computed, ref } from 'vue'
import { ChartCandlestick, ChartNoAxesCombined, Crosshair, Eye, Layers, ShieldAlert } from 'lucide-vue-next'
import { reportSections } from './analysisReport'
import { chartRows, periods } from './analysisChart'
import AnalysisChart from './AnalysisChart.vue'

const props = defineProps<{answer:string; busy:boolean; facts: Facts|null; charts:AnalysisEvents["charts"]|null; dark:boolean; focus:string}>()
const sections = computed(() => reportSections(props.answer, props.busy))
const chart = ref<InstanceType<typeof AnalysisChart>>()
const series = computed(() => {
  const result: Record<string,CandleRow<number>[]> = {}
  for (const name of periods) {
    const rows = chartRows(props.charts?.[name], typeof props.facts?.[name] === 'object' ? props.facts[name] : undefined)
    if (rows.length) result[name] = rows
  }
  return result
})
const icons: Record<string,Component> = {
  核心判断: Crosshair,
  趋势与动能: ChartNoAxesCombined,
  量价与关键区间: Layers,
  观察建议: Eye,
  风险与局限: ShieldAlert,
}
</script>

<template>
  <article aria-label="技术分析解读" :aria-busy="busy">
    <AnalysisChart v-if="Object.keys(series).length && facts" ref="chart" :series="series"
      :facts="facts" :dark="dark" :focus="focus" />
    <div v-for="({ title, lines }, index) in sections" :key="index" class="chapter"
      :class="{ lead: title === '核心判断', risk: title === '风险与局限' }">
      <h4 v-if="title">
        <component :is="icons[title]" :size="18" aria-hidden="true" />{{ title }}
      </h4>
      <div class="paragraphs">
        <p v-for="(line, i) in lines" :key="i" :class="{ labelled: line.label }">
          <button v-if="line.label && series[line.label]" class="locate" :aria-label="'查看' + line.label + '图解'"
            @click="chart?.locate(line.label, title, line.text)">
            {{ line.label }}<ChartCandlestick :size="14" />
          </button>
          <strong v-else-if="line.label">{{ line.label }}</strong>
          <span :class="{ 'typing-caret': busy && index === sections.length - 1 && i === lines.length - 1 }">{{ line.text }}</span>
        </p>
      </div>
    </div>
  </article>
</template>

<style scoped>
article { container-type: inline-size; margin: 18px 0 24px; overflow-wrap: anywhere; display: flex; flex-direction: column }
article > figure:first-child:not(:has(+ .lead)) { margin-top: 0 }
article > figure ~ .lead { order: -1 }
article > figure ~ .lead + .chapter { border-top: 1px solid var(--border); padding-top: 21px }
article > figure + .chapter:not(.lead) { margin-top: 22px }
.locate {
  display: inline-flex; align-items: center; align-self: start; justify-self: start; gap: 4px;
  font-size: 13px; font-weight: 600; padding: 4px 7px; border-radius: 6px;
  color: var(--blue); background: var(--soft); line-height: 1.5;
}
.locate:hover { box-shadow: inset 0 0 0 1px var(--blue) }
.chapter + .chapter { margin-top: 22px }
.chapter:not(.lead) + .chapter { border-top: 1px solid var(--border); padding-top: 21px }
h4 {
  margin: 0 0 12px; display: flex; gap: 8px; align-items: center;
  font-size: 17px; line-height: 1.5; color: var(--ink);
}
h4 svg { color: var(--blue); flex: none }
.lead {
  padding: 15px 20px; background: var(--soft);
  border-left: 3px solid var(--blue); border-radius: 3px 10px 10px 3px;
}
.lead h4 { color: var(--blue); margin-bottom: 6px }
p {
  margin: 0; font-size: 15px; line-height: 1.9; white-space: pre-wrap;
  color: color-mix(in srgb, var(--ink) 89%, var(--muted));
  text-autospace: normal;
  text-wrap: pretty;
}
p + p { margin-top: 10px }
.lead p { color: var(--ink); font-size: 16px; line-height: 1.8 }
.labelled {
  display: grid; grid-template-columns: 4.5em minmax(0, 1fr); gap: 16px;
  padding-left: 2px;
}
strong { color: var(--ink); font-size: 14px; line-height: inherit; padding-top: 1px }
.labelled + .labelled { border-top: 1px dashed var(--border); padding-top: 10px }
.risk h4 svg { color: var(--warning) }
.risk p { padding-left: 18px; position: relative }
.risk p::before {
  content: ''; position: absolute; top: .79em; left: 5px;
  width: 5px; height: 5px; border-radius: 50%; background: var(--warning);
}
@container (max-width: 530px) {
  .lead { padding: 12px 14px }
  h4 { font-size: 16px; margin-bottom: 9px }
  .lead p, p { font-size: 15px; line-height: 1.8 }
  .labelled { display: block; padding-left: 0 }
  .locate { margin-right: 8px; vertical-align: middle }
  strong { display: inline-block; margin-right: .7em; color: var(--blue); padding: 0 }
  .chapter + .chapter { margin-top: 18px }
  .chapter:not(.lead) + .chapter { padding-top: 17px }
}
</style>
