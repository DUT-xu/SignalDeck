<script setup lang="ts">
import type { SectorItem } from './types/ui'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { byTurnover, heatLevel, layoutTiles } from './heatmap'
import { color, formatTurnover, pct, price } from './market'

const props = defineProps<{items: SectorItem[]; tag: string}>()
defineEmits(['select', 'list'])
const surface = ref<HTMLElement>()
const tip = ref<HTMLElement>()
const size = ref({ width: 0, height: 0 })
const limit = defineModel<number>('limit', { required: true })
const active = ref('')
const hovered = ref('')
const ranked = computed(() => byTurnover(props.items))
const visible = computed(() => ranked.value.slice(0, limit.value === 10 ? 10 : 30))
const tiles = computed(() => layoutTiles(visible.value, size.value.width, size.value.height))
const focused = computed(() => visible.value.find((r) => r.code === active.value) ?? visible.value[0])
const peek = computed(() => hovered.value && visible.value.find((r) => r.code === hovered.value))
const scale = [-3, -2, -1, 0, 1, 2, 3]
type Tile = typeof tiles.value[number]
let observer: ResizeObserver
onMounted(() => {
  observer = new ResizeObserver(([entry]) => { size.value = entry!.contentRect })
  if (surface.value) observer.observe(surface.value)
})
onUnmounted(() => observer.disconnect())
watch([limit, () => props.tag], () => { active.value = ''; hovered.value = '' })

function position(tile: Tile) {
  const { x, y, w, h } = tile
  return {
    left: x + 'px', top: y + 'px', width: w + 'px', height: h + 'px',
    '--delay': Math.round(110 * (x / size.value.width + y / size.value.height)) + 'ms',
  }
}

// 光斑与浮层直接使用局部坐标，移动鼠标时无需重新计算整张热力图。
function highlight(event: PointerEvent, tile: Tile) {
  if (event.pointerType !== 'mouse') return
  const { offsetX, offsetY } = event
  const currentTarget = event.currentTarget as HTMLElement
  currentTarget.style.setProperty('--light-x', offsetX + 'px')
  currentTarget.style.setProperty('--light-y', offsetY + 'px')
  const x = tile.x + offsetX
  const y = tile.y + offsetY
  if (!tip.value) return
  const style = tip.value.style
  style.setProperty('--tip-x', (x + 232 < size.value.width ? x + 16 : x - 232) + 'px')
  style.setProperty('--tip-y', Math.max(8, Math.min(y - 58, size.value.height - 130)) + 'px')
  active.value = hovered.value = tile.row.code
}
function label(item: SectorItem) {
  return item.name + '　' + pct(item) + '　成交额 ' + formatTurnover(item.turnover)
}
</script>

<template>
  <div class="heatmap">
    <div v-if="ranked.length" class="heat-controls">
      <label>成交额
        <select v-model.number="limit" aria-label="热力图显示范围">
          <option :value="10">前 10</option>
          <option :value="30">前 30</option>
        </select>
      </label>
      <span>面积按成交额分配</span>
      <div class="scale" aria-label="涨跌幅色阶，绿色下跌，红色上涨，灰色平盘或无数据">
        <span>≤ −3%</span>
        <i v-for="level in scale" :key="level" :data-level="level"></i>
        <span>≥ +3%</span>
      </div>
    </div>
    <div ref="surface" v-show="ranked.length" class="tiles"
      @pointerleave="hovered = ''" @keydown="hovered = ''">
      <button
        v-for="tile in tiles" :key="tile.row.code"
        class="tile" :style="position(tile)" :data-level="heatLevel(tile.row.change)"
        :aria-label="label(tile.row)" aria-haspopup="dialog"
        @pointermove="highlight($event, tile)" @focus="active = tile.row.code"
        @click="hovered = ''; $emit('select', tile.row)"
      >
        <span v-if="tile.w >= 40 && tile.h >= 20" class="tile-copy">
          <b v-if="tile.w >= 51 && tile.h >= 39" :class="{ multiline: tile.h >= 84 }">{{ tile.row.name }}</b>
          <span v-if="tile.w >= 51" class="move">{{ pct(tile.row) }}</span>
          <span v-else-if="tile.row.name.length <= 2">{{ tile.row.name }}</span>
          <small v-if="tile.w >= 128 && tile.h >= 93">{{ formatTurnover(tile.row.turnover) }}</small>
        </span>
      </button>
      <div ref="tip" v-show="peek" class="heat-tip" aria-hidden="true">
        <template v-if="peek">
          <div><b>{{ peek.name }}</b><strong :class="color(peek)">{{ pct(peek) }}</strong></div>
          <div><span>最新点位</span>{{ price(peek.price) }}</div>
          <div><span>成交额</span>{{ formatTurnover(peek.turnover) }}</div>
        </template>
      </div>
    </div>
    <div v-if="focused" class="heat-foot">
      <button @click="$emit('select', focused)">
        <b>{{ focused.name }}</b>&#x3000;{{ price(focused.price) }}&#x3000;{{ pct(focused) }}&#x3000;成交额 {{ formatTurnover(focused.turnover) }}
      </button>
      <span>显示 {{ visible.length }} / {{ items.length }} 个板块</span>
      <span v-if="ranked.length < items.length">{{ items.length - ranked.length }} 个暂无有效成交额</span>
    </div>
    <div v-else class="no-map">
      暂无可绘制的成交额数据
      <button @click="$emit('list')">查看板块列表</button>
    </div>
  </div>
</template>

<style scoped>
.heatmap {
  --g3: #005842; --g2: #097859; --g1: #afe4d2;
  --r3: #a91735; --r2: #c5334a; --r1: #ffced2;
  --shine: #ffffff36;
  --shade: #0a163106;
  padding: 0 var(--pad); border-top: 1px solid var(--border);
}
.dark .heatmap {
  --g3: #008160; --g2: #09644f; --g1: #12433d;
  --r3: #d32e48; --r2: #a42a42; --r1: #602b40;
  --shine: #ffffff0e;
  --shade: #09132638;
}
.heat-controls, .heat-foot, .scale, label {
  display: flex; align-items: center; gap: 8px 18px; flex-wrap: wrap;
  color: var(--muted); font-size: 13px;
}
.heat-controls, .heat-foot { padding: 12px 0 }
label { gap: 8px; color: var(--ink) }
select {
  color: inherit; background: var(--surface); border: 1px solid var(--border);
  font: inherit; padding: 5px 8px; border-radius: 6px; cursor: pointer;
}
.scale { gap: 2px; margin-left: auto; font-size: 12px }
.scale span { margin-inline: 5px }
.scale i { width: clamp(13px, 1.8vw, 24px); height: 10px; border-radius: 2px; background: var(--tone) }
.tiles { position: relative; height: clamp(408px, 38vw, 535px); overflow: hidden; border-radius: 8px }
.tile {
  position: absolute; overflow: hidden; container-type: size; isolation: isolate;
  border: 1.5px solid var(--surface); border-radius: 7px; color: var(--text, var(--ink));
  background-color: var(--tone);
  background-image: linear-gradient(145deg, var(--shine), transparent 48%, var(--shade));
  box-shadow: inset 0 1px 0 #ffffff24, inset 0 0 0 1px #ffffff0a;
  line-height: 1.25; white-space: nowrap;
  transition: background-color .32s, box-shadow .18s;
}
[data-level="0"] { --tone: color-mix(in srgb, var(--muted) 22%, var(--surface)) }
[data-level="-1"] { --tone: var(--g1) }
[data-level="-2"] { --tone: var(--g2); --text: white }
[data-level="-3"] { --tone: var(--g3); --text: white }
[data-level="1"] { --tone: var(--r1) }
[data-level="2"] { --tone: var(--r2); --text: white }
[data-level="3"] { --tone: var(--r3); --text: white }
.tile-copy {
  pointer-events: none; position: absolute; inset: 0;
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  gap: clamp(2px, 3cqh, 8px); font-size: clamp(11px, min(11cqw, 21cqh), 18px);
  transition: transform .18s ease-out;
}
.tile-copy > * { flex: none }
.tile b { max-width: 94%; text-overflow: ellipsis; overflow: hidden }
.tile b.multiline {
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical;
  white-space: normal; overflow-wrap: anywhere; text-wrap: balance;
}
.tile .move { font-size: clamp(11px, min(10cqw, 19cqh), 17px); font-weight: 500 }
.tile small { color: inherit; font-size: 12px; opacity: .88 }
@container (min-width: 220px) and (min-height: 145px) {
  .tile-copy { font-size: 20px }
  .tile .move { font-size: 22px; font-weight: 600; letter-spacing: -.4px }
  .tile small { font-size: 13px }
}
.tile:focus-visible { outline: 2px solid var(--ink); outline-offset: -3px; z-index: 1 }
.heat-tip {
  position: absolute; top: 0; left: 0; z-index: 3; pointer-events: none;
  transform: translate(var(--tip-x), var(--tip-y)); width: 216px;
  border: 1px solid var(--border); border-radius: 10px; padding: 12px 14px;
  background: color-mix(in srgb, var(--surface) 96%, transparent);
  box-shadow: 0 8px 24px #08163330; backdrop-filter: blur(10px);
  font-size: 13px; line-height: 18px;
}
.heat-tip div { display: flex; justify-content: space-between; gap: 8px; margin-top: 6px }
.heat-tip div:first-child { margin: 0 0 8px; font-size: 14px }
.heat-tip b { overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow-wrap: anywhere }
.heat-tip strong { white-space: nowrap }
.heat-tip span { color: var(--muted) }
@media (hover: hover) and (pointer: fine) {
  .tile::before {
    content: ''; position: absolute; inset: 0; pointer-events: none;
    background: radial-gradient(circle 125px at var(--light-x, 50%) var(--light-y, 50%), #ffffff29, transparent);
    opacity: 0; transition: opacity .18s;
  }
  .tile:hover {
    box-shadow: inset 0 0 0 1.5px #ffffffc4, 0 4px 14px #08163344;
    z-index: 1;
  }
  .tile:hover::before { opacity: 1 }
  @media (prefers-reduced-motion: no-preference) {
    .tile:hover:not(:active) .tile-copy { transform: translateY(-1px) scale(1.025) }
  }
}
@media (prefers-reduced-motion: no-preference) {
  .tile:active .tile-copy { transform: scale(.96) }
  .tile { animation: heat-in .32s ease-out var(--delay) backwards }
  .heat-tip { animation: heat-fade .16s ease-out }
}
@keyframes heat-in {
  from { opacity: 0; transform: translateY(4px) scale(.975) }
  to { opacity: 1; transform: none }
}
@keyframes heat-fade { from { opacity: 0 } }
@media (prefers-reduced-motion: reduce) {
  .tiles .tile, .tiles .tile::before, .tiles .tile .tile-copy { transition: none; transform: none }
  .tiles .tile::before { display: none }
}
.heat-foot button { text-align: left; color: var(--ink); margin-right: auto; line-height: 1.6 }
.heat-foot button:hover, .no-map button { color: var(--blue) }
.no-map { min-height: 260px; display: grid; place-content: center; gap: 12px; color: var(--muted) }
@media (max-width: 680px) {
  .heat-tip { display: none }
  .heat-controls, .heat-foot { gap: 8px 12px; font-size: 12px }
  .scale { margin-left: 0 }
  .tiles { height: 520px }
}
</style>
