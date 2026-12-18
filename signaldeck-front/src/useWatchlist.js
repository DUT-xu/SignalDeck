import { computed, onMounted, onUnmounted, ref } from 'vue'
import { normalizeCodes } from './quotes.js'

export const WATCHLIST_LIMIT = 100

async function request(action, change, signal) {
  const res = await fetch('/api/watchlist' + (action ? '/' + action : ''), {
    credentials: 'include',
    cache: 'no-store',
    signal: AbortSignal.any([signal, AbortSignal.timeout(20000)]),
    ...(action ? {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(change),
    } : {}),
  })
  if (res.status === 401) throw new Error('expired')
  if (!res.ok) throw new Error('unavailable')
  const { code, data } = await res.json()
  if (code === 40100) throw new Error('expired')
  if (code !== 0) throw new Error(String(code))
  if (!data?.version || !Array.isArray(data.items)) throw new Error('unavailable')
  return data
}

// 访客沿用预览数据。登录账号仅在首次同步时读取自己实际保存过的本地列表。
export function useWatchlist(user, key, initial, guestDefaults, expire) {
  const watched = ref(user ? [] : initial ?? guestDefaults)
  const watchFull = computed(() => !!user && watched.value.length >= WATCHLIST_LIMIT)
  const records = ref({})
  const guestPins = ref([])
  if (!user) {
    try {
      const saved = JSON.parse(localStorage.getItem(key + '.pins'))
      if (Array.isArray(saved)) guestPins.value = watched.value.filter(code => saved.includes(code))
    } catch { /* 存储不可用时仅保留当前页面状态 */ }
  }
  const isPinned = code => user ? !!records.value[code]?.pinned : guestPins.value.includes(code)
  function saveGuest() {
    try {
      localStorage.setItem(key, JSON.stringify(watched.value))
      localStorage.setItem(key + '.pins', JSON.stringify(guestPins.value))
    } catch { /* 仅当前页面预览 */ }
    return true
  }
  const syncing = ref(false)
  const watchError = ref('')
  const version = ref('')
  const controller = new AbortController()
  const { signal } = controller
  const legacy = user && initial ? normalizeCodes(initial) : []
  const migrationPending = ref(legacy.length > 0)
  const canSkipImport = computed(() => migrationPending.value && !!version.value && !syncing.value)
  function skipImport() {
    migrationPending.value = false
    watchError.value = ''
  }

  function accept(view) {
    if (signal.aborted) return
    if (view.owner !== String(user.id)) throw new Error('expired')
    if (version.value === view.version) return
    records.value = Object.fromEntries(view.items.map(item => [item.thscode, item]))
    watched.value = view.items.map(item => item.thscode)
    version.value = view.version
  }

  async function syncWatch(action = '', change = {}) {
    if (!user || syncing.value || signal.aborted) return false
    syncing.value = true
    watchError.value = ''
    try {
      const view = await request(action, { version: version.value, ...change }, signal)
      accept(view)
      if (!action && migrationPending.value && !view.initialized) {
        accept(await request('import', { version: view.version, codes: legacy }, signal))
      }
      migrationPending.value = false
      return true
    } catch (error) {
      if (signal.aborted) return false
      if (error.message === 'expired') {
        expire()
        return false
      }
      if (error.message === '40900' || error.message === '40901') {
        watchError.value = error.message === '40901' ? '自选股已满，请先移除一项。' : '自选股已在其他设备更新，请核对后重试。'
        try {
          accept(await request('', null, signal))
        } catch (e) {
          if (e.message === 'expired') expire()
        }
      } else if (!action && migrationPending.value && version.value) {
        watchError.value = '原有自选暂未导入，本地记录已保留。'
      } else {
        watchError.value = error.message === '40400' ? '暂不支持该标的。' : '暂时无法同步自选股，请稍后重试。'
      }
      return false
    } finally {
      syncing.value = false
    }
  }

  async function toggle(s) {
    const i = watched.value.indexOf(s.code)
    if (i < 0 && watchFull.value) return false
    if (user) return syncWatch(i < 0 ? 'add' : 'remove', { thscode: s.code })
    if (i < 0) watched.value.push(s.code)
    else {
      watched.value.splice(i, 1)
      guestPins.value = guestPins.value.filter(c => c !== s.code)
    }
    return saveGuest()
  }

  function pin(code) {
    if (watchLocked.value || !watched.value.includes(code)) return
    const pinned = !isPinned(code)
    if (user) return syncWatch('edit', { thscode: code, pinned, remark: records.value[code].remark || '' })
    guestPins.value = pinned ? [...guestPins.value, code] : guestPins.value.filter(c => c !== code)
    watched.value.sort((a, b) => Number(isPinned(b)) - Number(isPinned(a)))
    return saveGuest()
  }

  // to 是移动后的最终下标。只在松手时提交一次完整顺序，避免逐行提交。
  function reorder(code, to) {
    const codes = [...watched.value]
    const i = codes.indexOf(code)
    if (watchLocked.value || i < 0 || i === to || !codes[to] || isPinned(code) !== isPinned(codes[to])) return
    codes.splice(i, 1)
    codes.splice(to, 0, code)
    if (user) return syncWatch('sort', { codes })
    watched.value = codes
    return saveGuest()
  }
  function move(code, step) {
    return reorder(code, watched.value.indexOf(code) + step)
  }

  if (user) {
    onMounted(() => syncWatch())
    onUnmounted(() => controller.abort())
  }
  const watchLocked = computed(() => !!user && (syncing.value || !version.value || migrationPending.value))
  return { watched, watchFull, records, watchLocked, syncing, watchError, syncWatch, toggle, move, version,
    canSkipImport, skipImport, pin, isPinned, reorder }
}
