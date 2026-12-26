import type { Ref } from 'vue'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

function preference<T extends boolean | number>(key: string, value: T): Ref<T> {
  const state = ref(value)
  try {
    state.value = JSON.parse(localStorage.getItem(key)!) ?? value
  } catch { /* 隐私模式下保留当前页面的偏好。 */ }
  watch(state, (next) => {
    try {
      localStorage.setItem(key, JSON.stringify(next))
    } catch { /* 存储不可用时仍可操作。 */ }
  })
  return state as Ref<T>
}

export function useMarketLayout(panel: Ref<string>, watching: Ref<boolean>, selected: Ref<unknown>) {
  const dark = preference<boolean>('sd.dark', false)
  const saved = preference<number>('sd.watchWidth', 30)
  const workspace = ref<HTMLElement>()
  const expanded = ref(false)
  const dragging = ref(false)
  const available = ref(1000)
  const min = computed(() => Math.max(20, Math.ceil(19000 / available.value)))
  const max = computed(() => Math.min(48, Math.floor(100 - 37000 / available.value)))
  const clamp = (n: number) => Math.min(max.value, Math.max(min.value, Math.round(n)))
  // 窗口缩小时只限制实际列宽，不覆盖用户在大屏上保存的比例。
  const draft = ref<number|null>(null)
  const ratio = computed(() => clamp(draft.value ?? (Number.isFinite(saved.value) ? saved.value : 30)))
  const columns = computed(() => ({
    '--split': 'minmax(0,' + ratio.value + 'fr) 20px minmax(0,' + (100 - ratio.value) + 'fr)',
  }))

  let startX: number, initial: number, observer: ResizeObserver
  function startDrag(event: PointerEvent) {
    if (event.button !== 0 || !event.isPrimary) return
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
    startX = event.clientX
    initial = ratio.value
    dragging.value = true
  }
  function move(event: PointerEvent) {
    if (dragging.value && (event.currentTarget as HTMLElement).hasPointerCapture(event.pointerId))
      draft.value = clamp(initial + (event.clientX - startX) * 100 / available.value)
  }
  function stopDrag() {
    if (draft.value !== null) saved.value = draft.value
    draft.value = null
    dragging.value = false
  }
  function reset() {
    saved.value = 30
  }
  function resizeKey(event: KeyboardEvent) {
    const step = event.shiftKey ? 5 : 1
    const next = ({
      ArrowLeft: ratio.value - step,
      ArrowRight: ratio.value + step,
      Home: min.value,
      End: max.value,
      Enter: 30,
    } as Record<string, number>)[event.key]
    if (next === undefined) return
    event.preventDefault()
    saved.value = clamp(next)
  }
  function escape(event: KeyboardEvent) {
    if (event.key !== 'Escape') return
    if (panel.value) panel.value = ''
    else expanded.value = false
  }
  watch([watching, selected], ([active, stock]) => {
    if (!active || !stock) expanded.value = false
  })
  onMounted(() => {
    observer = new ResizeObserver(([entry]) => {
      // 扣除分隔线的 20px。窄屏由 CSS 改为上下排列。
      available.value = Math.max(640, entry!.contentRect.width - 20)
    })
    observer.observe(workspace.value!)
    window.addEventListener('keydown', escape)
  })
  onUnmounted(() => {
    observer.disconnect()
    window.removeEventListener('keydown', escape)
  })
  return {
    dark, workspace, expanded, dragging, columns, ratio, min, max,
    startDrag, move, stopDrag, reset, resizeKey,
  }
}
