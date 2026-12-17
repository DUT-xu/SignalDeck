<script setup>
import { useId } from 'vue'
import { color } from './market'

defineProps(['stock'])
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
    :aria-label="stock.name + '近 20 个交易日收盘走势'"
  >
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
  </svg>
  <span v-else class="trend missing" aria-label="暂无走势">—</span>
</template>
