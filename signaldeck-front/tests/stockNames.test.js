import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveStockNames } from '../src/stockNames.js'

test('直接打开 AI 洞察，快照缺名时仅补查缺项且核对交易所', async () => {
  const names = {}
  const calls = []
  await resolveStockNames(['600460.SH', '600809.SH', '000568.SZ'], new AbortController().signal,
    (code, name) => { names[code] = name }, async (path, params) => {
      calls.push(path)
      if (path === 'quotes') return { items: [
        { thscode: '600809.SH', name: '山西汾酒' },
        { thscode: '600460.SH', name: '士兰微' },
        { thscode: '000568.SZ', name: null },
      ] }
      assert.equal(params.q, '000568')
      return [{ thscode: '000568.SH', name: '同号指数' }, { thscode: '000568.SZ', name: '泸州老窖' }]
    })
  assert.deepEqual(calls, ['quotes', 'search'])
  assert.deepEqual(names, { '600460.SH': '士兰微', '600809.SH': '山西汾酒', '000568.SZ': '泸州老窖' })
})

test('离开页面后不写入晚到的名称', async () => {
  const ctrl = new AbortController()
  const updates = []
  await resolveStockNames(['600460.SH'], ctrl.signal, code => updates.push(code), async () => {
    ctrl.abort()
    return { items: [{ thscode: '600460.SH', name: '士兰微' }] }
  })
  assert.deepEqual(updates, [])
})
