import type { SectorMap } from './types/market'
import type { SectorBoard, SectorQuery } from './types/ui'
import { series } from './market.ts'
import { dailyTrend, points } from './quotes.ts'

// 列表和热力图共用板块状态。热力图请求只有分类，仍要显式比较页码，防止把列表的一页当成整榜。
export function matchesSectorQuery(data: Partial<SectorQuery> | null, query: Partial<SectorQuery>) {
  return !!data && data.page === query.page && (Object.keys(query) as (keyof SectorQuery)[]).every((key) => data[key] === query[key])
}

// 排名和分页由后端完成。保留缺失值，避免将无报价或无历史的板块画成零。
export function sectorPage(data: SectorMap, query: Partial<SectorQuery>): SectorBoard {
  if (
    !Array.isArray(data.items) || !Number.isInteger(data.total) || data.total < 0 ||
    !matchesSectorQuery(data, query)
  ) throw new Error('unexpected sector page')
  return {
    ...data,
    items: data.items.map((row) => ({
      code: row.thscode,
      name: row.name || row.thscode,
      price: row.lastPrice,
      previousClose: row.previousClose,
      change: row.changePct,
      turnover: row.turnover,
      volume: row.volume,
      time: row.snapshotTime,
      points: points((row.recentCloses ?? []).slice(-20).map((day) => day.close)),
    })),
  }
}

// 仅用于未登录的「预览模拟行情」。成交额和成交量样例分别以亿元、亿股录入。
const samples: Record<SectorQuery["tag"], [string,number,number,number,number][]> = {
  industry: [
    ['半导体', 5326.84, 3.72, 865.23, 12.82],
    ['通信设备', 4119.37, 2.94, 527.61, 15.48],
    ['消费电子', 6823.91, 2.51, 412.08, 11.07],
    ['自动化设备', 3958.25, 1.87, 269.34, 6.51],
    ['光学光电子', 2549.68, 1.22, 198.71, 13.82],
    ['电池', 3620.86, 0.92, 468.14, 9.72],
    ['证券', 1329.56, 0.41, 165.08, 16.52],
    ['银行', 1852.53, -0.36, 156.17, 18.51],
    ['白酒', 2694.91, -0.62, 122.55, 1.04],
    ['煤炭开采', 2147.22, -1.09, 78.84, 7.35],
    ['化学制药', 3060.71, -1.41, 188.52, 12.83],
    ['房地产开发', 1474.28, -2.35, 103.43, 23.15],
  ],
  cn_concept: [
    ['光刻机', 2268.55, 4.65, 470.32, 10.67],
    ['算力租赁', 3627.32, 3.56, 786.48, 17.59],
    ['人形机器人', 2649.92, 2.87, 891.67, 26.54],
    ['低空经济', 1769.72, 2.63, 548.45, 15.74],
    ['先进封装', 2581.52, 1.79, 603.52, 13.11],
    ['商业航天', 3263.18, 1.34, 744.69, 18.35],
    ['固态电池', 2384.98, 0.31, 681.85, 19.32],
    ['创新药', 1899.58, -0.52, 305.56, 18.78],
    ['免税店', 1025.69, -1.13, 51.63, 3.68],
    ['光伏概念', 1948.68, -1.42, 665.22, 28.75],
    ['稀土永磁', 3076.87, -1.65, 243.49, 9.21],
    ['黄金概念', 3720.14, -2.22, 213.44, 9.21],
  ],
}

export function previewSectors(query: Partial<SectorQuery> & {tag: SectorQuery["tag"]}): SectorBoard {
  const { tag, sort, order, page, size } = query
  const key = sort === 'changePct' ? 'change' : 'turnover'
  const rows = samples[tag].map(([name, price, change, amount, vol], i) => ({
    code: String((tag === 'industry' ? 881000 : 886000) + i),
    name, price, change, turnover: amount * 1e8, volume: vol * 1e8,
  }))
  rows.sort((a, b) => (a[key] - b[key]) * (order === 'asc' ? 1 : -1))
  if (!page) return { tag, total: rows.length, items: rows }
  const items = rows.slice((page - 1) * size!, page * size!).map((row) => ({
    ...row, points: dailyTrend(series(row, 1)),
  }))
  return { ...query, total: rows.length, items }
}
