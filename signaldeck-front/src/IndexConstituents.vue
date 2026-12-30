<script setup lang="ts">
import { computed, ref } from 'vue'
import { ChevronDown, ChevronUp } from 'lucide-vue-next'
import type { StockId } from './types/ui'
import type { IndexBoard } from './types/market'
import { color, formatTurnover, pct, price } from './market'
import { timestamp } from './quotes'
import { previewIndexBoard } from './indexBoard'

const props = defineProps<{
  index: StockId
  board: IndexBoard | null
  status?: string
  preview: boolean
}>()
defineEmits<{ retry: []; select: [stock: StockId] }>()
const modes = { active: '成交额', gainers: '涨幅榜', losers: '跌幅榜' }
const mode = ref<keyof typeof modes>('active')
const collapsed = ref(false)
const data = computed(() => props.preview ? previewIndexBoard(props.index.code) : props.board)
const rows = computed(() => data.value?.[mode.value] ?? [])
const coverage = computed(() => data.value ? data.value.up + data.value.flat + data.value.down : 0)
</script>

<template>
  <section class="constituents" :aria-label="index.name + '成分股'" :aria-busy="status === 'loading'">
    <div class="heading">
      <button class="title" :aria-expanded="!collapsed" @click="collapsed = !collapsed">
        {{ index.name }}成分股
        <component :is="collapsed ? ChevronDown : ChevronUp" :size="16" />
      </button>
      <div v-if="data && coverage" class="breadth">
        <span class="up">涨 {{ data.up }}</span>
        <span class="flat">平 {{ data.flat }}</span>
        <span class="down">跌 {{ data.down }}</span>
        <span class="meter" aria-hidden="true">
          <i :style="{ flex: data.up }" /><i :style="{ flex: data.flat }" /><i :style="{ flex: data.down }" />
        </span>
      </div>
      <div v-if="!collapsed" class="periods" role="group" aria-label="成分股排名">
        <button v-for="(name,key) in modes" :key="key" :class="{ active: mode === key }"
          :aria-pressed="mode === key" @click="mode = key">{{ name }}</button>
      </div>
    </div>
    <template v-if="!collapsed">
      <div v-if="data" class="meta">
        <span>{{ mode === 'active' ? '按成交额排名' : mode === 'gainers' ? '按涨幅排名' : '按跌幅排名' }} · 最多 10 只</span>
        <span :class="{ warning: coverage < data.total }">有效报价 {{ coverage }} / {{ data.total }}</span>
        <span class="time">{{ preview ? '模拟数据' : '快照 ' + timestamp(data.snapshotTime) }}</span>
        <span v-if="data.stale || status === 'error'" class="warning">缓存</span>
      </div>
      <div v-if="status === 'error'" class="hint warning" role="alert">
        成分股行情暂时无法更新 <button @click="$emit('retry')">重试</button>
      </div>
      <p v-if="!data && status === 'loading'" class="hint" role="status">正在获取成分股行情…</p>
      <p v-else-if="data && !rows.length" class="hint" role="status">
        {{ !coverage ? '暂无有效报价' : mode === 'active' ? '暂无成交额数据' : mode === 'gainers' ? '暂无上涨成分股' : '暂无下跌成分股' }}
      </p>
      <div v-else-if="rows.length" class="ranking" :class="{ single: rows.length <= 5 }">
        <div v-for="part in Math.ceil(rows.length / 5)" :key="part" class="group">
          <div class="line labels" aria-hidden="true">
            <span>排名</span><span>名称 / 代码</span><span>最新价</span><span>涨跌幅</span><span>成交额</span>
          </div>
          <button v-for="(item, i) in rows.slice((part - 1) * 5, part * 5)" :key="item.thscode"
            class="line entry" :disabled="preview" :title="preview ? '模拟数据' : '查看' + item.name + '行情 · ' + timestamp(item.snapshotTime)"
            @click="$emit('select', { code: item.thscode, name: item.name })">
            <span class="rank">{{ (part - 1) * 5 + i + 1 }}</span>
            <span class="symbol"><b>{{ item.name }}</b><small>{{ item.thscode }}</small></span>
            <span>{{ price(item.lastPrice) }}</span>
            <strong :class="color({change: item.changePct})">{{ pct({change: item.changePct}) }}</strong>
            <span>{{ formatTurnover(item.turnover) }}</span>
          </button>
        </div>
      </div>
    </template>
  </section>
</template>

<style scoped>
.constituents { padding: 15px 20px 12px; margin-bottom: 18px }
.heading, .title, .breadth, .meter, .meta { display: flex; align-items: center }
.heading { flex-wrap: wrap; gap: 10px 22px }
.title { font-weight: 650; font-size: 17px; gap: 7px }
.title svg, .meta, .rank, .labels, small, .hint { color: var(--muted) }
.breadth { gap: 10px; font-size: 13px; font-weight: 600 }
.meter { width: 108px; height: 5px; overflow: hidden; border-radius: 4px }
.meter i { background: var(--up); height: 100% }
.meter i:nth-child(2) { background: var(--border) }
.meter i:last-child { background: var(--down) }
.periods, .time { margin-left: auto }
.meta { flex-wrap: wrap; gap: 4px 14px; font-size: 12px; margin: 8px 0 13px }
.warning { color: var(--warning) }
.hint { font-size: 14px; text-align: center; padding: 22px 0 }
.hint button, .entry:hover:enabled b, .title:hover { color: var(--blue) }
.ranking { display: grid; grid-template-columns: repeat(2, minmax(0,1fr)); gap: 0 26px }
.ranking.single { grid-template-columns: minmax(0,1fr) }
.line {
  width: 100%; display: grid; align-items: center; gap: 8px;
  grid-template-columns: 32px minmax(100px, 1fr) minmax(65px, 14%) minmax(70px, 16%) minmax(93px, 19%);
  padding: 0 10px; min-height: 38px; font-size: 14px; text-align: right;
}
.line > :first-child { text-align: center }
.labels { background: var(--paper); border-radius: 6px; font-size: 12px; min-height: 29px }
.labels span:nth-child(2), .symbol { text-align: left }
.symbol { display: flex; gap: 8px; align-items: baseline; flex-wrap: wrap; row-gap: 2px; min-width: 0 }
.symbol b { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-weight: 600 }
.symbol small { font-size: 12px }
.entry + .entry { border-top: 1px solid color-mix(in srgb, var(--border) 65%, transparent) }
.entry:enabled:hover, .entry:focus-visible { background: var(--soft) }
.entry:disabled { opacity: 1; cursor: default }
.rank { font-size: 13px }
.group:first-child .entry:nth-child(-n+4) .rank { color: var(--blue); font-weight: 700 }
.entry strong { font-size: 14px; border-radius: 5px; padding: 3px 6px; justify-self: end; background: color-mix(in srgb, currentColor 8%, transparent) }
@media (max-width: 1180px) {
  .entry { min-height: 49px }
  .symbol { flex-direction: column }
}
@media (max-width: 980px) {
  .ranking { grid-template-columns: minmax(0,1fr) }
  .group + .group .labels { display: none }
  .group + .group { border-top: 1px solid var(--border) }
  .entry { min-height: 39px }
  .symbol { flex-direction: row }
}
@media (max-width: 760px) {
  .constituents { padding: 12px; margin-bottom: 12px }
  .breadth { order: 3; flex-basis: 100% }
  .meter { flex: 1 }
  .line { gap: 4px; font-size: 13px; padding-inline: 2px; grid-template-columns: 26px 1fr 65px 70px 90px }
  .labels, .meta { font-size: 12px }
  .title { font-size: 15px }
  .heading { column-gap: 10px }
  .entry { min-height: 48px }
  .symbol { flex-direction: column }
  .symbol b { max-width: 100% }
  .time { margin-left: 0 }
  .periods button { padding: 6px 8px; font-size: 12px }
}
@media (max-width: 500px) {
  .line { grid-template-columns: minmax(76px, 1fr) 60px 64px 80px }
  .line > :first-child { display: none }
  .entry strong { padding: 3px; font-size: 13px }
  .symbol small { font-size: 11px }
  .periods { margin-left: 0 }
  .heading { justify-content: space-between }
}
@media (max-width: 365px) {
  .line { grid-template-columns: minmax(0, 1fr) 51px 56px 72px; font-size: 12px; gap: 2px; padding: 0 }
  .entry strong { font-size: 12px }
}
</style>
