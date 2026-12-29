import type { LoginUser, WatchChanges, WatchItem, Watchlist } from './types/account'
import type { StockId } from './types/ui'
type Action = keyof WatchChanges | ''
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { normalizeCodes } from './quotes.ts'

export const WATCHLIST_LIMIT = 100

// 标签页之间只发送变更信号，实际名单仍由已登录的自选接口确认。
export function openWatchUpdates() {
  try {
    if (typeof window !== 'undefined') return new window.BroadcastChannel('sd.watch.updates')
  } catch { /* 不支持跨页通知时仍可通过前台同步获取变更。 */ }
}

function notifyWatchUpdates() {
  const channel = openWatchUpdates()
  try {
    channel?.postMessage('changed')
  } catch {
    // 通知失败不改变已提交的自选操作结果。
  } finally {
    channel?.close()
  }
}

async function request(action: Action, change: ({version: string} & Partial<WatchChanges[keyof WatchChanges]>) | null, signal: AbortSignal): Promise<Watchlist> {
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
export function useWatchlist(user: LoginUser | null, key: string, initial: string[] | null, guestDefaults: string[], expire: () => void) {
  const watched = ref(user ? [] : initial ?? guestDefaults)
  const watchFull = computed(() => !!user && watched.value.length >= WATCHLIST_LIMIT)
  const records = ref<Record<string, WatchItem>>({})
  const guestPins = ref<string[]>([])
  if (!user) {
    try {
      const saved = JSON.parse(localStorage.getItem(key + '.pins')!)
      if (Array.isArray(saved)) guestPins.value = watched.value.filter(code => saved.includes(code))
    } catch { /* 存储不可用时仅保留当前页面状态 */ }
  }
  const isPinned = (code: string) => user ? !!records.value[code]?.pinned : guestPins.value.includes(code)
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

  function accept(view: Watchlist) {
    if (signal.aborted) return
    if (view.owner !== String(user!.id)) throw new Error('expired')
    if (version.value === view.version) return
    records.value = Object.fromEntries(view.items.map(item => [item.thscode, item]))
    watched.value = view.items.map(item => item.thscode)
    version.value = view.version
  }

  async function syncWatch(action: Action = '', change: Partial<WatchChanges[keyof WatchChanges]> & {version?: string} = {}) {
    if (!user || syncing.value || signal.aborted) return false
    syncing.value = true
    watchError.value = ''
    try {
      const view = await request(action, { version: version.value, ...change }, signal)
      accept(view)
      const importing = !action && migrationPending.value && !view.initialized
      if (importing) {
        accept(await request('import', { version: view.version, codes: legacy }, signal))
      }
      migrationPending.value = false
      if (!signal.aborted && (importing || action === 'add' || action === 'remove')) notifyWatchUpdates()
      return true
    } catch (error) {
      if (signal.aborted) return false
      if ((error as Error).message === 'expired') {
        expire()
        return false
      }
      if ((error as Error).message === '40900' || (error as Error).message === '40901') {
        watchError.value = (error as Error).message === '40901' ? '自选股已满，请先移除一项。' : '自选股已在其他设备更新，请核对后重试。'
        try {
          accept(await request('', null, signal))
        } catch (e) {
          if ((e as Error).message === 'expired') expire()
        }
      } else if (!action && migrationPending.value && version.value) {
        watchError.value = '原有自选暂未导入，本地记录已保留。'
      } else {
        watchError.value = (error as Error).message === '40400' ? '暂不支持该标的。' : '暂时无法同步自选股，请稍后重试。'
      }
      return false
    } finally {
      syncing.value = false
    }
  }

  async function toggle(s: Pick<StockId,"code">) {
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

  function pin(code: string) {
    if (watchLocked.value || !watched.value.includes(code)) return
    const pinned = !isPinned(code)
    if (user) return syncWatch('edit', { thscode: code, pinned, remark: records.value[code]!.remark || '' })
    guestPins.value = pinned ? [...guestPins.value, code] : guestPins.value.filter(c => c !== code)
    watched.value.sort((a, b) => Number(isPinned(b)) - Number(isPinned(a)))
    return saveGuest()
  }

  // to 是移动后的最终下标。只在松手时提交一次完整顺序，避免逐行提交。
  function reorder(code: string, to: number) {
    const codes = [...watched.value]
    const i = codes.indexOf(code)
    if (watchLocked.value || i < 0 || i === to || !codes[to] || isPinned(code) !== isPinned(codes[to])) return
    codes.splice(i, 1)
    codes.splice(to, 0, code)
    if (user) return syncWatch('sort', { codes })
    watched.value = codes
    return saveGuest()
  }
  function move(code: string, step: number) {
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
