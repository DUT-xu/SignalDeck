import { computed, onScopeDispose, ref } from 'vue'

// 流式报告逐段追加，已核验的整篇解读也可一次追加。网络结束后继续播放剩余文字。
export function useTypewriter(onComplete: () => void) {
  const text = ref('')
  const playing = ref(false)
  const instant = ref(false)
  const canSkip = computed(() => playing.value && !instant.value)
  let queue: string[] = [], timer: number | undefined, ended = false
  const segmenter = typeof Intl.Segmenter === 'function'
    ? new Intl.Segmenter('zh', { granularity: 'grapheme' }) : null

  function stop() {
    clearTimeout(timer)
    timer = undefined
    queue = []
    playing.value = false
    ended = true
  }
  function reset() {
    stop()
    text.value = ''
    ended = false
    instant.value = globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  }
  function drain() {
    timer = undefined
    const count = instant.value ? queue.length : Math.max(1, Math.ceil(queue.length / 35))
    text.value += queue.splice(0, count).join('')
    if (queue.length) timer = setTimeout(drain, 25)
    else if (ended) {
      stop()
      onComplete()
    }
  }
  function append(chunk: string) {
    if (ended || !chunk) return
    playing.value = true
    if (instant.value) {
      text.value += chunk
      return
    }
    const chars = segmenter ? Array.from(segmenter.segment(chunk), s => s.segment) : Array.from(chunk)
    queue = queue.concat(chars)
    if (timer === undefined) timer = setTimeout(drain, 25)
  }
  function skip() {
    if (!playing.value) return
    instant.value = true
    clearTimeout(timer)
    drain()
  }
  function finish() {
    if (ended) return
    ended = true
    if (!queue.length) drain()
  }
  onScopeDispose(stop)
  return { text, canSkip, reset, append, finish, skip, stop }
}
