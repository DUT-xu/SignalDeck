<script setup lang="ts">
import type { CandleRow, Amount } from './types/ui'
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
import { bands, rsi, subIndicator } from './indicators'

use([
  LineChart,
  CandlestickChart,
  BarChart,
  TooltipComponent,
  GridComponent,
  MarkLineComponent,
  CanvasRenderer,
])

const props = defineProps<{stock: { name: string; change?: Amount }; period:number; rows:CandleRow[]; preview?:boolean; dark?:boolean; detail?:boolean; analysis?:boolean; selection?:boolean}>()
const root = ref<HTMLDivElement>()
const cursor = ref<number|null>(null)
const overlay = defineModel<string>('overlay', { default: 'MA' })
const indicator = defineModel<string>('indicator', { default: 'VOL' })
const enabled = computed(() => props.detail && props.period > 0)
const lower = computed(() => enabled.value ? indicator.value : 'VOL')
const hints: Record<string, string> = { MA: '移动平均线 5 / 10 / 20 / 60', BOLL: '布林带 20 / 2',
  区间: '最近 20 根 K 线的最高价与最低价',
  VOL: '成交量', MACD: 'MACD 12 / 26 / 9', KDJ: 'KDJ 9 / 3 / 3', RSI: props.analysis ? 'RSI 14' : 'RSI 6 / 12 / 24' }
const visible = computed(() => enabled.value ? props.rows.slice(-60) : props.rows)
const active = computed(() => cursor.value ?? visible.value.length - 1)
const row = computed(() => visible.value[active.value])

// 先在完整历史上计算，再与可见 K 线取相同的尾部区间，读数与十字线共用下标。
function lines(data: Record<string,(number|null)[]>) {
  return Object.entries(data).map(([name, values], i) => ({
    name, values: values.slice(-visible.value.length), tone: ['ma5', 'ma10', 'ma20', 'ma60'][i]!,
  }))
}
const averages = computed(() => {
  if (!props.period) return []
  if (props.analysis && overlay.value === '区间') {
    // 只在统计窗口内画水平线，避免暗示更早的价格也受这两个价位约束。
    const window = visible.value.slice(-20)
    const level = (value: number) => visible.value.map((_, i) => i < visible.value.length - 20 ? null : value)
    return lines({
      '20期高': level(Math.max(...window.map(r => Number(r.candle[3])))),
      '20期低': level(Math.min(...window.map(r => Number(r.candle[2])))),
    })
  }
  if (enabled.value && overlay.value === 'BOLL') return lines(bands(props.rows))
  const periods = props.selection ? [20] : enabled.value ? [5, 10, 20, 60] : [5, 10]
  return lines(Object.fromEntries(periods.map(n => ['MA' + n, movingAverage(props.rows, n)])))
})
// 报告仅使用 RSI14，保留自选股页面原有的三组参数。
const studies = computed(() => lines(props.analysis && lower.value === 'RSI'
  ? { RSI14: rsi(props.rows, 14) } : subIndicator(props.rows, lower.value)))
const missingStudy = computed(() => studies.value.length > 0 &&
  !studies.value.some(s => s.values.some(Number.isFinite)))
const labels = ['开', '收', '低', '高']
const numbers = new Intl.NumberFormat('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
})
const numeric = (v: Amount | '-') => (typeof v === 'number' && Number.isFinite(v) ? numbers.format(v) : '—')
let chart: ReturnType<typeof init>, observer: ResizeObserver

function draw() {
  if (!root.value) return
  const rows = visible.value
  // 空数据时保留画布和实例，在新行情绘制前由局部遮罩隔离上一只股票。
  if (!rows.length) return
  const narrow = root.value.clientWidth < 520
  const style = getComputedStyle(root.value)
  const css = (name: string) => style.getPropertyValue('--' + name).trim()
  const colors = { up: css('up'), down: css('down'), flat: css('muted') }
  const last = rows.at(-1)!
  // 复权 K 线的价格刻度可能与最新快照不同，标记使用图中最后一根的收盘价。
  const close = props.period ? last.candle[1] : last.close
  const marker = props.stock.change! > 0 ? colors.up
    : props.stock.change! < 0 ? colors.down : colors.flat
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
  const volume = lower.value === 'VOL'
  const lineSeries = ({ name, values, tone }: ReturnType<typeof lines>[number]) => ({
    name, type: 'line', data: values, showSymbol: false, silent: true,
    lineStyle: { color: css(tone), width: 1.45, type: name.startsWith('20期') ? 'dashed' : 'solid' },
  })
  const lowerSeries = volume ? [{
    type: 'bar', name: '成交量', data: rows.map(r => r.volume),
    itemStyle: props.period ? {
      color: ({ dataIndex }: {dataIndex:number}) => volumeColor(rows[dataIndex]!.candle, colors), opacity: 0.75,
    } : { color: '#86aaff' },
  }] : studies.value.map(s => s.name === 'MACD' ? {
    name: s.name, type: 'bar', data: s.values, z: 1,
    itemStyle: { color: ({ value }: {value:number}) => value >= 0 ? colors.up : colors.down, opacity: 0.78 },
  } : lineSeries(s))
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
      { ...grid, top: 16, height: enabled.value ? '57%' : '68%' },
      { ...grid, top: enabled.value ? '68%' : '77%', bottom: 26 },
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
            ? (index: number) => {
                const count = Math.max(2, Math.floor((chart.getWidth() - grid.right) / 94))
                return index % Math.ceil(rows.length / count) === 0
              }
            : narrow ? 119 : 59,
          showMaxLabel: true,
          formatter: (label: string) =>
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
      {
        gridIndex: 1, show: !volume && !missingStudy.value, position: 'right', splitNumber: 2,
        ...(lower.value === 'RSI' ? { min: 0, max: 100 } : {}),
        axisLabel: { color: css('muted'), hideOverlap: true, fontSize: 11 },
        splitLine: { lineStyle: { color: css('border'), type: 'dashed' } },
      },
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
      ...averages.value.map(lineSeries),
      ...lowerSeries.map(s => ({ ...s, xAxisIndex: 1, yAxisIndex: 1 })),
    ],
  }, true)
}

onMounted(() => {
  if (!root.value) return
  chart = init(root.value)
  // 十字线联动顶部读数，避免浮窗遮挡实体与均线。
  chart.on('updateAxisPointer', (event) => {
    const {axesInfo} = event as {axesInfo?: {axisDim:string; value:number}[]}
    const index = axesInfo?.find((axis) => axis.axisDim === 'x')?.value
    cursor.value = index != null && Number.isInteger(index) && visible.value[index] ? index : null
  })
  chart.on('globalout', () => { cursor.value = null })
  observer = new ResizeObserver(() => {
    if (!root.value) return
    if (root.value.clientWidth === chart.getWidth() &&
        root.value.clientHeight === chart.getHeight()) return
    const changed = (root.value.clientWidth < 520) !== (chart.getWidth() < 520)
    chart.resize()
    if (changed) draw()
  })
  observer.observe(root.value)
  draw()
})
watch([visible, () => props.period, () => props.dark, () => props.stock.change, overlay, lower], () => {
  cursor.value = null
  draw()
}, { flush: 'post' })
onUnmounted(() => {
  observer.disconnect()
  chart.dispose()
})
</script>
<template>
  <div class="readout" :class="{ 'candle-details': enabled }">
    <time v-if="enabled" :title="row?.partial ? '该周期数据尚未完整' : ''">
      {{ ['分时', '日K', '周K', '月K'][period] }} · {{ row?.label ?? '—' }}{{ row?.partial ? ' *' : '' }}
    </time>
    <template v-if="period">
      <span v-for="i in [0, 3, 2, 1]" :key="i">
        {{ labels[i] }} <b>{{ numeric(row?.candle[i]) }}</b>
      </span>
    </template>
    <span v-else>价格 <b>{{ numeric(row?.close) }}</b></span>
    <span>成交量 <b>{{ formatVolume(row?.volume) }}</b></span>
  </div>
  <div class="averages" :class="{ technical: enabled }">
    <div v-if="enabled" class="study-switch" role="group" aria-label="主图指标">
      <button v-for="name in analysis && rows.length >= 20 ? ['MA', 'BOLL', '区间'] : ['MA', 'BOLL']" :key="name" :title="hints[name]"
        :aria-pressed="overlay === name" @click="overlay = name">{{ name }}</button>
    </div>
    <span v-for="ma in averages" :key="ma.name" class="line-key" :style="{ color: 'var(--' + ma.tone + ')' }">
      {{ ma.name }} {{ price(ma.values[active]) }}
    </span>
    <span v-if="!enabled">{{ row?.label ?? '—' }}{{ row?.partial ? '（数据未完整）' : '' }}</span>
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
    <div v-else-if="missingStudy" class="missing-study">有效数据不足，无法绘制 {{ lower }}</div>
  </div>
  <div v-if="enabled" class="study-footer">
    <div class="study-switch" role="group" aria-label="副图指标">
      <button v-for="name in ['VOL', 'MACD', 'KDJ', 'RSI']" :key="name" :title="hints[name]"
        :aria-pressed="indicator === name" @click="indicator = name">{{ name }}</button>
    </div>
    <div class="study-values">
      <span v-if="lower === 'VOL'">成交量 {{ formatVolume(row?.volume) }}</span>
      <span v-for="s in studies" :key="s.name"
        :class="s.name === 'MACD' ? (s.values[active]! > 0 ? 'up' : s.values[active]! < 0 ? 'down' : '') : 'line-key'"
        :style="s.name === 'MACD' ? {} : {color: 'var(--' + s.tone + ')'}">
        {{ s.name }} {{ numeric(s.values[active]) }}
      </span>
    </div>
  </div>
</template>
