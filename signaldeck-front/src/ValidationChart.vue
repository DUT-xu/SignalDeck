<script setup lang="ts">
type Point = {id: string; a:number|null; b:number|null; countA?:number; countB?:number}
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { BarChart, LineChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { strategies, pct } from './validation'

use([GridComponent, TooltipComponent, BarChart, LineChart, CanvasRenderer])
const props = defineProps<{rows:Point[]; bars?:boolean; dark:boolean; unit:string}>()
const root = ref<HTMLDivElement>()
let chart: ReturnType<typeof init>, observer: ResizeObserver

function render() {
  if (!chart || !root.value) return
  const css = getComputedStyle(root.value)
  const color = (name: string) => css.getPropertyValue('--' + name).trim()
  const bars = props.bars
  const rate = props.unit === 'rate'
  const narrow = root.value.clientWidth < 460
  chart.setOption({
    animation: false,
    color: [color('blue'),color('ma10')],
    grid: { top: 12, bottom: 8, left: 4, right: 16, containLabel: true },
    tooltip: {
      trigger: 'axis', confine: true, renderMode: 'richText', backgroundColor: color('surface'),
      borderColor: color('border'), textStyle: { color: color('ink'), fontSize: 13 },
      axisPointer: { type: bars ? 'shadow' : 'line' },
      formatter(items: {dataIndex:number}[]) {
        if (!items[0]) return ''
        const row = props.rows[items[0].dataIndex]
        if (!row) return ''
        return [row.id, ...strategies.map((name,i) => {
          const value = i ? row.b : row.a
          const count = i ? row.countB : row.countA
          return name + '   ' + pct(value,!rate && props.unit !== 'drawdown') + (bars ? '   ' + (count || 0) + ' 次' : '')
        })].join('\n')
      },
    },
    xAxis: {
      type: 'category', data: props.rows.map(r => r.id), boundaryGap: bars || props.rows.length === 1,
      axisTick: { show: false }, axisLine: { show: false },
      axisLabel: { color: color('muted'), margin: 14, fontSize: narrow ? 10 : 12,
        interval: bars ? 0 : 'auto', hideOverlap: true, formatter: (v: string) => bars ? v : v.slice(5) },
    },
    yAxis: { type: 'value', scale: !bars, min: rate ? 0 : undefined, max: rate ? 100 : undefined,
      splitNumber: 4, axisLabel: { color: color('muted'), formatter: (v: number) => +v.toFixed(2) + '%' },
      splitLine: { lineStyle: { color: color('border'), type: 'dashed' } } },
    series: strategies.map((name,i) => ({
      name, type: bars ? 'bar' : 'line', data: props.rows.map(r => i ? r.b : r.a),
      barMaxWidth: 24, barGap: '20%', itemStyle: { borderRadius: bars ? 3 : 0 },
      showSymbol: props.rows.length < 16, symbol: 'circle', symbolSize: 7,
      lineStyle: { width: 2.5, type: i ? 'solid' : 'dashed' },
    })),
  }, true)
}
onMounted(() => {
  if (!root.value) return
  chart = init(root.value)
  observer = new ResizeObserver(() => { chart.resize(); render() })
  observer.observe(root.value)
  render()
})
watch(() => [props.rows,props.dark,props.unit], render, { flush: 'post' })
onUnmounted(() => { observer?.disconnect(); chart?.dispose() })
</script>

<template><div ref="root" class="validation-chart" role="img" :aria-label="(bars ? '评分分组' : '双榜趋势') + '，共 ' + rows.length + ' 组数据'"></div></template>
<style scoped>
.validation-chart { width: 100%; height: 264px; margin-top: 14px }
@media(max-width:650px){ .validation-chart { height: 210px } }
</style>
