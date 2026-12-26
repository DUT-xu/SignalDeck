import type { Headline } from './types/ui'
import type { Channel } from './types/market'
const day = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' })
const clock = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Shanghai', hour: '2-digit', minute: '2-digit', second: '2-digit',
})
export const newsDay = (ms?: number | null) => day.format(ms!)
export const newsTime = (ms?: number | null) => ms ? clock.format(ms) : '—'

export function newsAge(ms: number | null, now: number) {
  if (!ms) return '—'
  const minutes = Math.floor((now - ms) / 60000)
  if (minutes < -1) return newsDay(ms) + ' ' + newsTime(ms).slice(0, 5)
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return minutes + ' 分钟前'
  if (minutes < 1440) return Math.floor(minutes / 60) + ' 小时前'
  return newsDay(ms)
}

// 仅对可生成缩略图的封面请求站内接口。WebP 等其他格式直接使用列表中的原图。
export function topicImage(url: string, featured?: boolean) {
  const name = /^https:\/\/u\.thsi\.cn\/imgsrc\/news\/([a-zA-Z0-9_-]+\.(?:jpe?g|png))$/.exec(url)
  return name ? '/api/market/news/cover?file=' + name[1] + (featured ? '&featured=true' : '') : url
}

// 置顶专题保留上游顺序，其余以时间倒序展示。字符串 ID 防止长整数丢精度。
export function mergeNews(current: Headline[], incoming: Headline[], channel: Channel) {
  // 同一条消息跨页出现时，用新内容覆盖旧内容。Map 保留首次插入位置，避免专题重复或换位。
  const unique = new Map<string, Headline>()
  for (const item of [...current, ...incoming]) {
    if (item.id) unique.set(item.id, item)
  }
  const items = [...unique.values()]
  if (channel !== 'topics') items.sort((a, b) => b.time! - a.time!)
  return items
}

export function newsLink(url?: string | null) {
  try {
    const link = new URL(url!)
    if (['https:', 'http:'].includes(link.protocol) && !link.username && !link.password &&
        !link.port && /(^|\.)10jqka\.com\.cn$/.test(link.hostname)) return link.href
  } catch { /* 无原文链接时照常显示站内摘要。 */ }
  return ''
}

// 在惰性模板内提取文本，外部 HTML 不挂载到页面，不加载嵌入的脚本或图片。
export function plainNews(html?: string | null) {
  if (!html) return ''
  const template = document.createElement('template')
  template.innerHTML = html
  const fragment = template.content
  fragment.querySelectorAll('script, style, iframe, noscript').forEach((el) => el.remove())
  fragment.querySelectorAll('p, br, div, li, tr, h2, h3').forEach((el) => el.after('\n'))
  return fragment.textContent.replace(/\n{3,}/g, '\n\n').trim()
}

// 快讯全天更新。按上海工作日的盘中时段加快刷新，休市时降低频率，不依赖行情交易日历。
export function newsDelay(now: number) {
  const local = new Date(now + 8 * 3600000)
  const minutes = local.getUTCHours() * 60 + local.getUTCMinutes()
  const active = local.getUTCDay() % 6 && ((minutes >= 555 && minutes < 690) ||
    (minutes >= 780 && minutes < 900))
  return active ? 60000 : 300000
}

// 仅用于免登录预览。访客不会触发真实资讯请求。
const samples: Record<Channel,[string,string,string?][]> = {
  flash: [
    ['沪深两市成交额突破万亿元', '午后市场交投活跃，电子、电力设备等行业成交额居前。'],
    ['半导体板块走强，多只设备股拉升', '芯片制造、先进封装等细分方向同步走高。', '异动'],
    ['多地公布新一批城市更新项目', '项目涉及老旧片区改造、地下管网升级和公共设施建设。'],
    ['新能源汽车产业链午后回暖', '整车、电池及汽车零部件板块涨幅扩大。'],
    ['电网设备企业公布新一轮订单进展', '多家公司发布中标公告，涉及输变电设备和配电自动化产品。'],
    ['消费电子板块盘中拉升', '光学元件和智能穿戴相关个股表现活跃。', '异动'],
  ],
  moves: [
    ['储能设备 · 海外订单', '多家企业披露海外储能项目的交付计划。', '拉升'],
    ['半导体 · 设备更新', '设备企业公布新产品验证进度。', '放量'],
    ['电力 · 需求回升', '多地电力负荷上升，电力板块出现异动。', '上涨'],
  ],
  notices: [
    ['年度股东大会决议公告', '股东大会审议通过年度报告、利润分配等议案。'],
    ['关于股份回购进展的公告', '公司披露本月回购股份数量及累计回购进度。'],
    ['关于重大项目中标的公告', '公司收到项目中标通知书，合同尚待正式签订。'],
  ],
  topics: [
    ['算力需求增长，哪些环节在加快扩产？', '算力中心 → 高速互联 → 光模块', '算力扩产'],
    ['从整车到零部件，透视智能驾驶产业链', '智能驾驶 → 车载芯片 → 传感器', '产业观察'],
    ['新型储能进入规模化应用阶段', '新能源消纳 → 储能系统 → 电池'],
    ['一图读懂上市公司分红季', '现金分红 → 股息率 → 长期回报'],
    ['电网投资提速，设备更新释放新需求', '配电网升级 → 智能电表 → 设备更新'],
  ],
}
export function previewNews(channel: Channel, date?: string) {
  const base = channel === 'topics' ? Date.now() - 180000 : Date.parse((date || newsDay()) + 'T14:46:00+08:00')
  return samples[channel].map(([title, summary, label], i) => ({
    id: channel + i, title, summary, label, time: base - i * 540000,
  }))
}
