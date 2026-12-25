<script setup lang="ts">
import type { SectorQuery, SectorItem, SectorBoard } from './types/ui'
import { computed, ref } from 'vue'
import { ChevronLeft, ChevronRight, List, PanelsTopLeft } from 'lucide-vue-next'
import SectorHeatmap from './SectorHeatmap.vue'
import SectorDetail from './SectorDetail.vue'
import TrendLine from './TrendLine.vue'
import { color, formatTurnover, formatVolume, pct, price } from './market'
import { timestamp } from './quotes'
import { matchesSectorQuery } from './sectors'

const props = defineProps<{data: SectorBoard | null; status?: string; preview: boolean; dark: boolean}>()
const query = defineModel<SectorQuery>('query', { required: true })
const heatmap = defineModel<boolean>('heatmap', { required: true })
const mapLimit = ref(window.matchMedia('(max-width: 680px)').matches ? 10 : 30)
const selected = ref<SectorItem | null>(null)
defineEmits(['retry', 'expired', 'selection'])

const tags = { industry: '行业', cn_concept: '概念' }
const sortable = { changePct: '涨跌幅', turnover: '成交额' }
// 新请求完成前保留表头及同类分页，避免快速翻页时重建控件或显示旧排名。
const beforeQuotes = computed(() => props.data?.previousCloseOnly === true)
const current = computed(() => matchesSectorQuery(props.data, heatmap.value ? { tag: query.value.tag } : query.value))
const offset = computed(() => (query.value.page - 1) * query.value.size)
const pageCount = computed(() => !heatmap.value && props.data?.page && props.data.tag === query.value.tag
  ? Math.ceil(props.data.total / query.value.size) : 0)
const pages = computed(() => {
  const last = pageCount.value
  if (last <= 7) return Array.from({ length: last }, (_, i) => i + 1)
  const current = query.value.page
  if (current <= 4) return [1, 2, 3, 4, 5, null, last]
  if (current >= last - 3) return [1, null, last - 4, last - 3, last - 2, last - 1, last]
  return [1, null, current - 1, current, current + 1, null, last]
})
const snapshot = computed(() => {
  // 报价来自不同批次时，按当前页最早的快照时间标注。
  const times = props.data?.items.map((item) => item.time).filter((n): n is number => Number.isFinite(n))
  return times?.length ? timestamp(Math.min(...times)) : ''
})

function changeTag(tag: SectorQuery["tag"]) {
  if (tag !== query.value.tag) query.value = { ...query.value, tag, page: 1 }
}
function sortBy(sort: SectorQuery["sort"]) {
  const order = query.value.sort === sort && query.value.order === 'desc' ? 'asc' : 'desc'
  query.value = { ...query.value, sort, order, page: 1 }
}
function go(page: number) {
  if (page >= 1 && page <= pageCount.value && page !== query.value.page)
    query.value = { ...query.value, page }
}
</script>

<template>
  <section class="sectors" aria-label="板块行情" :aria-busy="status === 'loading'">
    <div class="sector-head">
      <h2>板块行情</h2>
      <div class="periods" role="group" aria-label="板块分类">
        <button
          v-for="(name, tag) in tags"
          :key="tag"
          :aria-pressed="tag === query.tag"
          :class="{ active: tag === query.tag }"
          @click="changeTag(tag)"
        >{{ name }}</button>
      </div>
      <small v-if="preview">模拟数据</small>
      <small v-else-if="snapshot" :style="{ visibility: current ? 'visible' : 'hidden' }">快照 {{ snapshot }}</small>
      <div class="periods views" role="group" aria-label="板块视图">
        <button :class="{ active: !heatmap }" :aria-pressed="!heatmap" @click="heatmap = false">
          <List :size="15" />列表
        </button>
        <button :class="{ active: heatmap }" :aria-pressed="heatmap" @click="heatmap = true">
          <PanelsTopLeft :size="15" />热力图
        </button>
      </div>
    </div>
    <div v-if="beforeQuotes || (current && data && (data.stale || status === 'error' || data.unavailableCount))" class="sector-notice" role="status">
      <span v-if="beforeQuotes" class="waiting">{{ heatmap ? '暂无最新报价，成交额更新后自动显示热力图。' : '暂无最新报价，按代码展示昨收点位。报价更新后自动恢复排行。' }}</span>
      <span v-if="current && status === 'error'">更新失败，正在显示上次行情。<button @click="$emit('retry')">重试</button></span>
      <span v-else-if="current && data && data.stale">当前显示缓存行情</span>
      <span v-if="current && data && data.unavailableCount">{{ data.unavailableCount }} 个板块暂无报价，未参与排名</span>
    </div>
    <SectorHeatmap
      v-if="heatmap && current && data && data.items.length"
      v-model:limit="mapLimit"
      :items="data.items"
      :tag="query.tag"
      @select="selected = $event"
      @list="heatmap = false"
    />
    <table v-if="!heatmap" :class="{ previous: beforeQuotes }" :aria-label="tags[query.tag] + (beforeQuotes ? '板块昨收' : '板块排行')">
      <thead>
        <tr>
          <th class="rank">{{ beforeQuotes ? '序号' : '排名' }}</th>
          <th class="name">板块名称<small v-if="!beforeQuotes">最新点位</small></th>
          <th v-if="beforeQuotes" class="symbol">代码</th>
          <th class="spark">近 20 日</th>
          <th v-if="beforeQuotes" class="previous-price">昨收点位</th>
          <th v-else class="spot">最新点位</th>
          <th
            v-for="(name, field) in (beforeQuotes ? {} : sortable)"
            :key="field"
            :aria-sort="query.sort === field ? (query.order === 'asc' ? 'ascending' : 'descending') : 'none'"
          >
            <button @click="sortBy(field)" :aria-label="'按' + name + (query.sort === field && query.order === 'desc' ? '升序' : '降序')">
              {{ name }}
              <svg width="13" height="16" viewBox="0 0 14 16" fill="currentColor" aria-hidden="true">
                <path d="M2 7L7 1L12 7Z" />
                <path d="M2 9L7 15L12 9Z" />
              </svg>
            </button>
            <small v-if="field === 'turnover'">成交量</small>
          </th>
          <th v-if="!beforeQuotes" class="qty">成交量</th>
        </tr>
      </thead>
      <tbody v-if="current && data && data.items.length">
        <tr v-for="(item, i) in data.items" :key="item.code" @click="selected = item">
          <td class="rank">{{ offset + i + 1 }}</td>
          <th scope="row" class="name">
            <button aria-haspopup="dialog" @click.stop="selected = item">{{ item.name }}</button>
            <small>{{ beforeQuotes ? item.code : price(item.price) }}</small>
          </th>
          <td v-if="beforeQuotes" class="symbol">{{ item.code }}</td>
          <td class="spark"><TrendLine :stock="item" /></td>
          <td v-if="beforeQuotes" class="previous-price">{{ price(item.previousClose) }}</td>
          <template v-else>
            <td class="spot">{{ price(item.price) }}</td>
            <td :class="color(item)"><strong>{{ pct(item) }}</strong></td>
            <td>{{ formatTurnover(item.turnover) }}<small>{{ formatVolume(item.volume) }}</small></td>
            <td class="qty">{{ formatVolume(item.volume) }}</td>
          </template>
        </tr>
      </tbody>
    </table>
    <div v-if="!current || !data?.items.length" class="sector-message" :class="{ 'with-pager': pageCount }" role="status">
      <template v-if="status === 'error'">
        暂时无法获取板块行情。<button @click="$emit('retry')">重新加载</button>
      </template>
      <template v-else-if="!current">正在加载板块行情…</template>
      <template v-else>暂无板块行情</template>
    </div>
    <div v-if="pageCount && data" class="sector-pages" role="group" aria-label="板块分页">
      <small aria-live="polite">共 {{ data.total }} 个板块</small>
      <button aria-label="上一页" :disabled="query.page === 1" @click="go(query.page - 1)">
        <ChevronLeft :size="16" />
      </button>
      <template v-for="(page, i) in pages" :key="i">
        <button v-if="page" class="number" :aria-current="page === query.page ? 'page' : undefined" @click="go(page)">
          {{ page }}
        </button>
        <span v-else class="number" aria-hidden="true">…</span>
      </template>
      <select aria-label="选择板块页码" :value="query.page" @change="go(Number(($event.target as HTMLSelectElement).value))">
        <option v-for="page in pageCount" :key="page" :value="page">{{ page }} / {{ pageCount }}</option>
      </select>
      <button aria-label="下一页" :disabled="query.page === pageCount" @click="go(query.page + 1)">
        <ChevronRight :size="16" />
      </button>
    </div>
    <SectorDetail
      @selection="$emit('selection', $event)"
      v-if="selected" :item="selected" :tag="query.tag" :preview="preview" :dark="dark"
      :board="data" :board-error="status === 'error'" @close="selected = null" @expired="$emit('expired')"
    />
  </section>
</template>

<style scoped>
.sectors {
  --pad: clamp(14px, 2vw, 24px);
  --row-height: 56px;
  margin-top: 18px;
  overflow: hidden;
}
.sector-head, .sector-pages, .sector-message, .sector-notice {
  display: flex;
  align-items: center;
  padding-inline: var(--pad);
}
.sector-head { flex-wrap: wrap; gap: 8px 20px; padding-block: 15px }
.sector-head h2 { font-size: 19px }
.sector-head .periods button { padding-inline: 18px }
.sector-head small { margin-left: auto }
.sector-head .views button { display: flex; align-items: center; gap: 5px; padding-inline: 12px }
.views { margin-left: auto }
.sector-head small + .views { margin-left: 0 }
.sector-notice { gap: 12px; flex-wrap: wrap; color: var(--warning); font-size: 13px; padding-bottom: 12px }
.waiting, .symbol { color: var(--muted) }
.symbol { text-align: left }
.previous .spark { width: 30% }
.previous .trend { max-width: 230px }
.previous thead th { height: 40px }
.sector-message { min-height: calc(6 * var(--row-height) + 54px); justify-content: center; color: var(--muted) }
.sector-message.with-pager { min-height: calc(6 * var(--row-height)) }
.sector-message button, .sector-notice button { color: var(--blue) }
table { width: 100%; table-layout: fixed; border-collapse: collapse; text-align: right }
th, td { padding: 0 6px; border-top: 1px solid var(--border); white-space: nowrap }
tr > :first-child { padding-left: var(--pad) }
tr > :last-child { padding-right: var(--pad) }
.rank, .name { text-align: left }
.rank { width: 7%; color: var(--muted); font-size: 13px }
.name { width: 17%; white-space: normal; overflow-wrap: anywhere }
.spark { width: 19%; text-align: center }
.spark .trend { height: 32px; max-width: 190px; margin: auto }
.qty { width: 16% }
thead { background: color-mix(in srgb, var(--paper) 78%, var(--surface)); color: var(--muted) }
thead th { font-size: 13px; font-weight: 400 }
thead button { min-height: 40px; display: inline-flex; gap: 4px; align-items: center }
thead button:focus-visible { outline-offset: -1px }
th[aria-sort]:not([aria-sort=none]) button { color: var(--blue); font-weight: 600 }
thead path { opacity: .32 }
[aria-sort=ascending] path:first-child, [aria-sort=descending] path:last-child { opacity: 1 }
tbody tr { height: var(--row-height); cursor: pointer }
.name button { text-align: left; overflow-wrap: anywhere }
tbody tr:hover .name button { color: var(--blue) }
tbody tr:hover { background: var(--soft) }
table small, .sector-pages select { display: none }
.sector-pages { gap: 4px; border-top: 1px solid var(--border); padding-block: 10px }
.sector-pages small { margin-right: auto }
.sector-pages button, .sector-pages span {
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border-radius: 6px;
  font-size: 14px;
}
.sector-pages button:disabled { color: var(--muted); cursor: default; opacity: .5 }
.sector-pages [aria-current], .sector-pages button:enabled:hover { color: var(--blue); background: var(--soft) }
.sector-pages [aria-current] { font-weight: 700 }
@media (max-width: 980px) {
  .sectors { --row-height: 51px }
  table { font-size: 14px }
  .spark { width: 16% }
}
@media (max-width: 850px) {
  table, .rank, thead th { font-size: 12px }
  .spark { width: 13% }
  .qty { width: 17% }
}
@media (max-width: 680px) {
  .sectors { --row-height: 58px; --pad: 10px; margin-top: 12px }
  .sector-head { padding-block: 10px; gap: 6px 12px }
  .sector-head h2 { font-size: 17px }
  .sector-head .periods button { padding-inline: 14px; font-size: 13px }
  .sector-head small, .sector-pages small { font-size: 12px }
  .sector-head small { order: 3; width: 100%; margin: 0 }
  .sector-head .views { margin-left: auto }
  .sector-head .views button { padding-inline: 7px }
  table { font-size: 13px }
  .rank, .spot, .qty, .symbol, .sector-pages .number { display: none }
  .name { width: 29%; padding-left: var(--pad) }
  .spark { width: 20% }
  .spark .trend { height: 26px }
  th, td { padding: 0 3px }
  tr > :nth-child(6) { padding-right: var(--pad); width: 30% }
  table small { display: block; font-size: 11px; margin-top: 3px }
  thead th { height: 48px }
  thead button { min-height: 28px }
  thead small { margin-top: 0; padding-bottom: 4px }
  .sector-pages select { display: block; background: var(--surface); color: var(--ink); border: 1px solid var(--border); border-radius: 6px; padding: 6px }
  .sector-pages button { width: 40px; height: 40px }
  .sector-pages { padding-block: 6px }
}
@media (max-width: 450px) {
  .sector-head { column-gap: 6px }
  .sector-head .periods button { padding-inline: 7px; font-size: 12px }
  .sector-head .views svg { display: none }
  table:not(.previous) .spark { display: none }
  .name { width: 36% }
  tr > :nth-child(6) { width: 38% }
  .sector-head small { font-size: 11px }
}
@media (max-width: 360px) {
  table { font-size: 12px }
  .sector-pages button { width: 33px }
}
</style>
