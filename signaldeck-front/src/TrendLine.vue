<script setup lang="ts">
import type { ScreenStock } from './types/ui'
import { computed, useId } from 'vue'
import { color } from './market'

const props = defineProps<{stock: Pick<ScreenStock,"name"|"change"|"trendDays"|"points">; highlight?:boolean}>()
// 直接使用折线末点，避免收盘走势与盘中快照不一致时标记偏移。
const endpoint = computed(() => props.stock.points!.split(' ').at(-1))
const label = computed(() => props.stock.name + '近 ' + (props.stock.trendDays ?? 20) + ' 个交易日收盘走势')
const gradient = 'trend-' + useId()
</script>

<template>
  <svg
    v-if="stock.points"
    class="trend"
    :class="color(stock)"
    viewBox="0 0 120 60"
    preserveAspectRatio="none"
    role="img"
    :aria-label="label"
  >
    <title>{{ label }}</title>
    <defs>
      <linearGradient :id="gradient" x2="0" y2="1">
        <stop stop-color="currentColor" stop-opacity=".21" />
        <stop offset="1" stop-color="currentColor" stop-opacity="0" />
      </linearGradient>
    </defs>
    <polygon
      :points="'0,60 ' + stock.points + ' 120,60'"
      :fill="'url(#' + gradient + ')'"
    />
    <polyline
      :points="stock.points"
      stroke="currentColor"
      stroke-width="1.6"
      stroke-linejoin="round"
      vector-effect="non-scaling-stroke"
      fill="none"
    />
    <g v-if="highlight" stroke="currentColor" stroke-linecap="round">
      <path :d="'M' + endpoint + 'h0'" stroke-width="12" stroke-opacity=".15" vector-effect="non-scaling-stroke" />
      <path :d="'M' + endpoint + 'h0'" stroke-width="6" vector-effect="non-scaling-stroke" />
    </g>
  </svg>
  <span v-else class="trend missing" aria-label="暂无走势">—</span>
</template>
