<script setup lang="ts">
import type { PropType } from 'vue'
import { computed, nextTick, ref, useId } from 'vue'
import { Search, ChevronDown, Check } from 'lucide-vue-next'

const props = defineProps({ boards: { type: Array as PropType<[string, string][]>, required: true } })
const selected = defineModel<string>()
const listId = useId()
const input = ref<HTMLInputElement>()
const list = ref<HTMLElement>()
const open = ref(false)
const query = ref('')
const active = ref(0)
const name = computed(() => props.boards.find(([code]) => code === selected.value)?.[1] || '')
const options = computed(() => {
  const text = query.value.trim().toUpperCase()
  return text ? props.boards.filter(([code, label]) =>
    label.toUpperCase().includes(text) || code.toUpperCase().includes(text)) : props.boards
})

function reveal() {
  nextTick(() => list.value?.children[active.value]?.scrollIntoView({ block: 'nearest' }))
}
function show() {
  if (open.value) return
  open.value = true
  active.value = Math.max(0, options.value.findIndex(([code]) => code === selected.value))
  reveal()
}
function close() {
  open.value = false
  query.value = ''
}
// 输入只用于本地过滤，确认目录中的选项后才触发榜单请求。
function choose(code: string) {
  selected.value = code
  close()
  input.value?.blur()
}
function keydown(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    close()
    input.value?.blur()
    return
  }
  if (event.key === 'Enter') {
    event.preventDefault()
    if (open.value && options.value[active.value]) choose(options.value[active.value]![0])
    return
  }
  if (!['ArrowUp', 'ArrowDown'].includes(event.key)) return
  event.preventDefault()
  if (!open.value) return show()
  const count = options.value.length
  if (!count) return
  active.value = (active.value + (event.key === 'ArrowDown' ? 1 : -1) + count) % count
  reveal()
}
</script>

<template>
  <div class="industry-picker">
    <Search :size="16" aria-hidden="true" />
    <input ref="input" role="combobox" aria-label="选择行业" aria-autocomplete="list"
      :aria-expanded="open" :aria-controls="listId" autocomplete="off" maxlength="40"
      :aria-activedescendant="open && options.length ? listId + '-' + active : undefined"
      :value="open ? query : name" :title="name" placeholder="输入行业名称或代码"
      @focus="show" @blur="close" @keydown="keydown"
      @input="query = ($event.target as HTMLInputElement).value; active = 0; reveal()" />
    <button type="button" tabindex="-1" :aria-label="open ? '收起行业列表' : '展开行业列表'"
      @mousedown.prevent @click="open ? input?.blur() : input?.focus()">
      <ChevronDown :size="16" :class="{ flipped: open }" />
    </button>
    <div v-show="open" :id="listId" ref="list" class="options" role="listbox" aria-label="行业列表">
      <div v-for="([code, label], i) in options" :id="listId + '-' + i" :key="code" role="option"
        :aria-selected="code === selected" :class="{ highlighted: i === active }"
        @mousedown.prevent @click="choose(code)">
        <span>{{ label }}</span><small>{{ code }}</small>
        <Check v-if="code === selected" :size="15" />
      </div>
      <div v-if="!options.length" role="status">未找到匹配的行业</div>
    </div>
  </div>
</template>

<style scoped>
.industry-picker {
  display: flex; align-items: center; position: relative; width: 224px; max-width: 100%;
  padding-left: 11px; gap: 8px; border: 1px solid var(--border); border-radius: 9px;
  color: var(--muted); background: var(--paper);
}
.industry-picker:focus-within { border-color: var(--blue); background: var(--surface); box-shadow: 0 0 0 3px var(--soft) }
input { flex: 1; min-width: 0; height: 38px; font-size: 16px; font-weight: 600; color: var(--ink); outline: none; text-overflow: ellipsis }
input:focus { font-weight: 400 }
input::placeholder { color: var(--muted); font-size: 14px }
button { display: grid; place-items: center; width: 34px; height: 38px }
.flipped { transform: rotate(180deg) }
.options {
  position: absolute; z-index: 4; top: calc(100% + 7px); left: -1px;
  width: min(288px, 85vw); max-height: min(320px, 42dvh); overflow-y: auto; overscroll-behavior: contain;
  background: var(--surface); border: 1px solid var(--border); border-radius: 10px;
  padding: 5px; box-shadow: 0 10px 26px #081c421a;
}
[role=option] { display: grid; grid-template-columns: 1fr auto 15px; align-items: center; gap: 9px; padding: 9px 10px; border-radius: 6px; cursor: pointer; color: var(--ink) }
[role=option]:hover, .highlighted { background: var(--soft) }
[role=option][aria-selected=true] { color: var(--blue); font-weight: 600 }
[role=status] { text-align: center; padding: 16px }
@media (max-width: 650px) { .industry-picker { width: 100% } .options { width: calc(100% + 2px) } }
</style>
