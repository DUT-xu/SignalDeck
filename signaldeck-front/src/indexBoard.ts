import type { IndexBoard } from './types/market'

// 模拟模式只演示布局和排名，使用虚构名称和代码，不暗示真实成分归属。
export function previewIndexBoard(code: string): IndexBoard {
  const names = ['示例科技', '示例能源', '示例制造', '示例电气', '示例电子',
    '示例材料', '示例医药', '示例通信', '示例设备', '示例软件']
  const offset = Number(code.slice(3, 6)) % names.length
  const changes = [2.32, -0.62, 1.78, 0, -1.27, 3.58, -2.54, 0.07, -0.55, 1.56]
  const active = names.map((_, i) => {
    const id = (i + offset) % names.length
    return {
      name: names[id]!, thscode: 'DEMO' + String(id + 1).padStart(2, '0'),
      lastPrice: 87.12 - id * 6.07, changePct: changes[id]!,
      turnover: (101 - i * 8) * 1e8, snapshotTime: 0,
    }
  })
  const gainers = active.filter(s => s.changePct > 0).sort((a,b) => b.changePct - a.changePct)
  const losers = active.filter(s => s.changePct < 0).sort((a,b) => a.changePct - b.changePct)
  return { code, total: active.length, up: gainers.length, flat: 1, down: losers.length,
    snapshotTime: 0, stale: false, active, gainers, losers }
}
