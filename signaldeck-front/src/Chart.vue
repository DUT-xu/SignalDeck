<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { init, use, graphic } from 'echarts/core'
import { LineChart, CandlestickChart, BarChart } from 'echarts/charts'
import { TooltipComponent, GridComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { candleColors, formatVolume, volumeColor } from './market'
use([
  LineChart,
  CandlestickChart,
  BarChart,
  TooltipComponent,
  GridComponent,
  CanvasRenderer,
])
const props = defineProps(['stock', 'period', 'rows', 'preview'])
const root = ref()
let chart, observer
function draw() {
  const rows = props.rows
  const narrow = root.value.clientWidth < 520
  const axis = {
    type: 'category',
    data: rows.map((r) => r.label),
    boundaryGap: !!props.period,
    axisTick: { show: false },
    axisLine: { show: false },
  }
  const grid = { left: narrow ? 53 : 72, right: 18 }
  const numeric = (n) =>
    Number.isFinite(n)
      ? n.toLocaleString('zh-CN', { maximumFractionDigits: 4 })
      : '—'
  function tooltip(items) {
    const row = rows[items[0]?.dataIndex]
    if (!row) return ''
    const values = row.candle
      ? ['开盘', '收盘', '最低', '最高'].map(
          (label, i) => label + '  ' + numeric(row.candle[i]),
        )
      : ['价格  ' + numeric(row.close)]
    return [
      row.label + (row.partial ? '（数据未完整）' : ''),
      ...values,
      '成交量  ' + formatVolume(row.volume),
    ].join('\n')
  }
  chart.setOption(
    {
      animation: false,
      tooltip: {
        trigger: 'axis',
        confine: true,
        renderMode: 'richText',
        formatter: tooltip,
      },
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
      grid: [
        { ...grid, top: 16, height: '71%' },
        { ...grid, top: '79%', height: '12%' },
      ],
      xAxis: [
        { ...axis, axisLabel: { show: false } },
        {
          ...axis,
          gridIndex: 1,
          axisLabel: {
            color: '#646e83',
            hideOverlap: true,
            interval: props.period ? 'auto' : narrow ? 119 : 59,
            alignMaxLabel: 'right',
          },
        },
      ],
      yAxis: [
        {
          scale: true,
          splitNumber: 5,
          axisLabel: { color: '#59657a' },
          splitLine: { lineStyle: { color: '#e9edf6' } },
        },
        { gridIndex: 1, show: false },
      ],
      series: [
        props.period
          ? {
              type: 'candlestick',
              name: '价格',
              data: rows.map((r) => r.candle),
              itemStyle: {
                color: candleColors.up,
                color0: candleColors.down,
                borderColor: candleColors.up,
                borderColor0: candleColors.down,
                borderColorDoji: candleColors.flat,
              },
            }
          : {
              type: 'line',
              name: '价格',
              data: rows.map((r) => r.close),
              showSymbol: false,
              lineStyle: { color: '#104aff', width: 2 },
              areaStyle: {
                color: new graphic.LinearGradient(0, 0, 0, 1, [
                  { offset: 0, color: '#609affaa' },
                  { offset: 1, color: '#ecf5ff55' },
                ]),
              },
            },
        {
          type: 'bar',
          name: '成交量',
          xAxisIndex: 1,
          yAxisIndex: 1,
          data: rows.map((r) => r.volume),
          itemStyle: props.period
            ? {
                color: ({ dataIndex }) => volumeColor(rows[dataIndex].candle),
                opacity: 0.75,
              }
            : { color: '#86aaff' },
        },
      ],
    },
    true,
  )
}
onMounted(() => {
  chart = init(root.value)
  observer = new ResizeObserver(() => {
    chart.resize()
    draw()
  })
  observer.observe(root.value)
  draw()
})
watch(() => [props.rows, props.period], draw)
onUnmounted(() => {
  observer.disconnect()
  chart.dispose()
})
</script>
<template>
  <div
    ref="root"
    class="chart"
    role="img"
    :aria-label="stock.name + (preview ? '模拟' : '') + '行情图'"
  ></div>
</template>
