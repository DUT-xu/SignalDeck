import type { Ref } from 'vue'
import { onUnmounted, ref, watch } from 'vue'

export function useWatchDrag(watched: Ref<string[]>, isPinned: (code: string) => boolean, reorder: (code: string, to: number) => void, locked: Ref<boolean>, watching: Ref<boolean>) {
  const draggingCode = ref('')
  const insertion = ref(-1)
  let frame: number
  let drag: {id:number; code:string; box:HTMLElement; rows:NodeListOf<Element>; start:number; end:number; origin:number; x?:number; y?:number} | null

  function cancel() {
    cancelAnimationFrame(frame)
    drag = null
    draggingCode.value = ''
    insertion.value = -1
  }

  function locate() {
    if (!drag || drag.x == null || drag.y == null) return
    const { box, y, x, start, end, rows } = drag
    const bounds = box.getBoundingClientRect()
    if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) {
      insertion.value = -1
      return
    }
    const top = box.querySelector('.captions')!.getBoundingClientRect().bottom
    // 靠近列表边缘时连续滚动，长列表也能一次拖到底。
    const speed = y < top + 28 ? -9 : y > bounds.bottom - 28 ? 9 : 0
    if (speed) box.scrollTop += speed
    const first = rows[0]!.getBoundingClientRect()
    const slot = Math.round((y - first.top) / first.height)
    insertion.value = Math.max(start, Math.min(end, slot))
    if (speed) frame = requestAnimationFrame(locate)
  }

  function begin(event: PointerEvent, code: string) {
    if (locked.value || drag || event.button !== 0 || !event.isPrimary) return
    const handle = (event.target as Element).closest('.stock-grip')
    if (!handle && (event.pointerType !== 'mouse' || (event.target as Element).closest('.stock-pin'))) return
    const box = (event.currentTarget as Element).closest<HTMLElement>('.watch')!
    const rows = box.querySelectorAll('.watch-item')
    const codes = watched.value
    if (rows.length !== codes.length) return
    const sameGroup = (c: string) => isPinned(c) === isPinned(code)
    const start = codes.findIndex(sameGroup)
    const end = codes.findLastIndex(sameGroup) + 1
    if (end - start < 2) return
    (event.target as Element).closest('button')!.setPointerCapture(event.pointerId)
    drag = { id: event.pointerId, code, box, rows, start, end, origin: event.clientY }
  }

  function update(event: PointerEvent) {
    if (!drag || drag.id !== event.pointerId) return
    if (!draggingCode.value && Math.abs(event.clientY - drag.origin) < 5) return
    draggingCode.value = drag.code
    drag.x = event.clientX
    drag.y = event.clientY
    cancelAnimationFrame(frame)
    locate()
  }

  function finish(event: PointerEvent) {
    if (!drag || drag.id !== event.pointerId) return
    const { code, box } = drag
    const slot = insertion.value
    if (draggingCode.value) {
      // 拖动结束后浏览器仍可能合成 click，不能因此切换右侧 K 线。
      const stop = (e: Event) => e.stopPropagation()
      box.addEventListener('click', stop, { capture: true, once: true })
      setTimeout(() => box.removeEventListener('click', stop, true), 0)
    }
    cancel()
    if (slot >= 0) reorder(code, slot - Number(slot > watched.value.indexOf(code)))
  }

  watch([watched, locked, watching], cancel, { deep: true })
  onUnmounted(cancel)
  return { draggingCode, insertion, begin, update, finish, cancel }
}
