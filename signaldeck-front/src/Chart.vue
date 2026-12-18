<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { init, use, graphic } from 'echarts/core'
import { LineChart, CandlestickChart, BarChart } from 'echarts/charts'
import {
  TooltipComponent,
  GridComponent,
  MarkLineComponent,
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { formatVolume, movingAverage, price, volumeColor } from './market'

use([
  LineChart,
  CandlestickChart,
  BarChart,
  TooltipComponent,
  GridComponent,
  MarkLineComponent,
  CanvasRenderer,
])

const props = defineProps(['stock', 'period', 'rows', 'preview', 'dark'])
const root = ref()
const cursor = ref(null)
const active = computed(() => cursor.value ?? props.rows.length - 1)
const row = computed(() => props.rows[active.value] ?? props.rows.at(-1))
const averages = computed(() =>
  props.period
    ? [5, 10].map((size) => ({
        name: 'MA' + size,
        values: movingAverage(props.rows, size),
      }))
    : [],
)
const labels = ['开', '收', '低', '高']
const numbers = new Intl.NumberFormat('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
})
const numeric = (v) => (Number.isFinite(v) ? numbers.format(v) : '—')
let chart, observer

function draw() {
  const rows = props.rows
  // 空数据时保留画布和实例，在新行情绘制前由局部遮罩隔离上一只股票。
  if (!rows.length) return
  const narrow = root.value.clientWidth < 520
  const style = getComputedStyle(root.value)
  const css = (name) => style.getPropertyValue('--' + name).trim()
  const colors = { up: css('up'), down: css('down'), flat: css('muted') }
  const last = rows.at(-1)
  // 复权 K 线的价格刻度可能与最新快照不同，标记使用图中最后一根的收盘价。
  const close = props.period ? last.candle[1] : last.close
  const marker = props.stock.change > 0 ? colors.up
    : props.stock.change < 0 ? colors.down : colors.flat
  const axis = {
    type: 'category',
    data: rows.map((r) => r.label),
    boundaryGap: !!props.period,
    axisTick: { show: false },
    axisLine: { show: false },
    axisPointer: {
      label: { show: false },
      lineStyle: { type: 'dashed', color: css('muted') },
    },
  }
  const grid = { left: 4, right: Math.max(65, price(close).length * 8 + 12) }
  const main = props.period
    ? {
        type: 'candlestick',
        data: rows.map((r) => r.candle),
        itemStyle: {
          color: colors.up,
          color0: colors.down,
          borderColor: colors.up,
          borderColor0: colors.down,
          borderColorDoji: colors.flat,
        },
      }
    : {
        type: 'line',
        data: rows.map((r) => r.close),
        showSymbol: false,
        lineStyle: { color: css('blue'), width: 2 },
        areaStyle: {
          color: new graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#609aff88' },
            { offset: 1, color: '#609aff00' },
          ]),
        },
      }
  chart.setOption({
    animation: false,
    tooltip: { trigger: 'axis', showContent: false },
    axisPointer: { link: [{ xAxisIndex: 'all' }] },
    grid: [
      { ...grid, top: 16, height: '68%' },
      { ...grid, top: '77%', bottom: 26 },
    ],
    xAxis: [
      { ...axis, axisLabel: { show: false } },
      {
        ...axis,
        gridIndex: 1,
        axisLabel: {
          color: css('muted'),
          hideOverlap: true,
          alignMinLabel: 'left',
          alignMaxLabel: 'right',
          // 分隔线移动时按当前绘图区宽度重算标签间距。
          interval: props.period
            ? (index) => {
                const count = Math.max(2, Math.floor((chart.getWidth() - grid.right) / 94))
                return index % Math.ceil(rows.length / count) === 0
              }
            : narrow ? 119 : 59,
          showMaxLabel: true,
          formatter: (label) =>
            props.period === 1 && label.length === 10 ? label.slice(5) : label,
        },
      },
    ],
    yAxis: [
      {
        scale: true,
        position: 'right',
        splitNumber: narrow ? 4 : 5,
        axisLabel: { color: css('muted'), hideOverlap: true },
        splitLine: { lineStyle: { color: css('border') } },
      },
      { gridIndex: 1, show: false },
    ],
    series: [
      {
        ...main,
        name: '价格',
        markLine: Number.isFinite(close) ? {
          silent: true,
          symbol: 'none',
          data: [{ yAxis: close }],
          lineStyle: { color: marker, type: 'dashed', width: 1, opacity: 0.65 },
          label: {
            formatter: price(close),
            color: css('surface'),
            backgroundColor: marker,
            padding: [4, 5],
            borderRadius: 4,
            distance: 1,
            opacity: 1,
          },
        } : undefined,
      },
      ...averages.value.map(({ name, values }) => ({
        name,
        type: 'line',
        data: values,
        showSymbol: false,
        silent: true,
        lineStyle: { color: css(name.toLowerCase()), width: 1.45 },
      })),
      {
        type: 'bar',
        name: '成交量',
        xAxisIndex: 1,
        yAxisIndex: 1,
        data: rows.map((r) => r.volume),
        itemStyle: props.period
          ? {
              color: ({ dataIndex }) => volumeColor(rows[dataIndex].candle, colors),
              opacity: 0.75,
            }
          : { color: '#86aaff' },
      },
    ],
  }, true)
}

onMounted(() => {
  chart = init(root.value)
  // 十字线联动顶部读数，避免浮窗遮挡实体与均线。
  chart.on('updateAxisPointer', ({ axesInfo }) => {
    const index = axesInfo?.find((axis) => axis.axisDim === 'x')?.value
    cursor.value = Number.isInteger(index) && props.rows[index] ? index : null
  })
  chart.on('globalout', () => { cursor.value = null })
  observer = new ResizeObserver(() => {
    if (root.value.clientWidth === chart.getWidth() &&
        root.value.clientHeight === chart.getHeight()) return
    const changed = (root.value.clientWidth < 520) !== (chart.getWidth() < 520)
    chart.resize()
    if (changed) draw()
  })
  observer.observe(root.value)
  draw()
})
watch(() => [props.rows, props.period, props.dark, props.stock.change], () => {
  cursor.value = null
  draw()
}, { flush: 'post' })
onUnmounted(() => {
  observer.disconnect()
  chart.dispose()
})
</script>
<template>
  <div class="readout">
    <template v-if="period">
      <span v-for="i in [0, 3, 2, 1]" :key="i">
        {{ labels[i] }} <b>{{ numeric(row?.candle[i]) }}</b>
      </span>
    </template>
    <span v-else>价格 <b>{{ numeric(row?.close) }}</b></span>
    <span>成交量 <b>{{ formatVolume(row?.volume) }}</b></span>
  </div>
  <div class="averages">
    <span v-for="ma in averages" :key="ma.name" :class="ma.name">
      {{ ma.name }}　{{ price(ma.values[active]) }}
    </span>
    <span>{{ row?.label ?? '—' }}{{ row?.partial ? '（数据未完整）' : '' }}</span>
  </div>
  <div class="chart">
    <div
      ref="root"
      class="chart-canvas"
      role="img"
      :aria-hidden="!rows.length"
      :aria-label="stock.name + (preview ? '模拟' : '') + '行情图'"
    ></div>
    <div v-if="!rows.length" class="placeholder" role="status">
      <slot />
    </div>
  </div>
</template>
