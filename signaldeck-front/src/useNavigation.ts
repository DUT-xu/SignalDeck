import { ref, watch } from 'vue'
import type { LoginUser } from './types/account'
import type { NewsChannel } from './types/ui'

export const tabs = ['行情', '自选股', '资讯', 'AI洞察'] as const
export const insights = ['个股分析', '板块选股', '策略验证'] as const
const channels: readonly NewsChannel[] = ['flash', 'watch', 'moves', 'notices', 'topics']
export type Tab = typeof tabs[number]

// 只恢复当前历史条目的导航。身份由 App 的会话检查决定，不从浏览器历史推断。
export function useNavigation(user: LoginUser | null, entry: History = window.history) {
  const scope = user ? 'user:' + user.id : 'guest'
  const state: Record<string, unknown> | undefined = entry.state?.sdNavigation
  const saved = state?.scope === scope ? state : undefined
  const tab = ref<Tab>(tabs.find(name => name === saved?.tab) ?? '行情')
  const insight = ref(insights.find(name => name === saved?.insight) ?? '个股分析')
  const channel = ref<NewsChannel>(channels.find(name => name === saved?.channel) ?? 'flash')

  watch([tab, insight, channel], ([tab, insight, channel]) => {
    try {
      const sdNavigation = { scope, tab, insight, channel }
      entry.replaceState({ ...entry.state, sdNavigation }, '')
    } catch {
      // 浏览器限制历史写入时，本次页面内仍可正常切换。
    }
  }, { flush: 'sync' })
  return { tab, insight, channel }
}
