import test from 'node:test'
import assert from 'node:assert/strict'
import { createMarketPolling } from '../src/marketPolling.ts'

function setup(t, start, calendar = async () => true) {
  const at = (local) => Date.parse(local + '+08:00')
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: at(start) })
  const calls = { calendar: 0, refresh: 0, expired: 0 }
  const polling = createMarketPolling(
    (signal) => { calls.calendar++; return calendar(signal) },
    () => calls.refresh++,
    () => calls.expired++,
  )
  t.after(polling.pause)
  async function until(local) {
    t.mock.timers.tick(at(local) - Date.now())
    await Promise.resolve()
  }
  return { calls, polling, until }
}

test('午休和切回前台不发请求，13 点恢复，继续每 30 秒刷新', async (t) => {
  const { calls, polling, until } = setup(t, '2026-12-17T11:29:00')
  await polling.schedule()
  await until('2026-12-17T11:29:30')
  assert.equal(calls.refresh, 1)
  await until('2026-12-17T11:30:00')
  await polling.schedule(true)
  await until('2026-12-17T12:59:59')
  assert.equal(calls.refresh, 1)
  await until('2026-12-17T13:00:00')
  await until('2026-12-17T13:00:30')
  assert.equal(calls.refresh, 3)
  assert.equal(calls.calendar, 1)
  polling.pause()
  await until('2026-12-17T13:05:00')
  assert.equal(calls.refresh, 3)
})

test('周五收盘后跳过周末，跨日检查日历，节假日不拉行情', async (t) => {
  const { calls, polling, until } = setup(t, '2026-12-18T14:59:30', async () => calls.calendar > 1)
  await polling.schedule()
  await until('2026-12-18T15:00:00')
  await until('2026-12-19T10:00:00')
  await polling.schedule(true)
  await until('2026-12-21T09:14:59')
  assert.equal(calls.calendar, 0)
  await until('2026-12-21T09:15:00')
  await until('2026-12-21T13:00:00')
  await polling.schedule(true)
  assert.equal(calls.calendar, 1)
  assert.equal(calls.refresh, 0)
  await until('2026-12-22T09:15:00')
  assert.equal(calls.calendar, 2)
  assert.equal(calls.refresh, 1)
})

test('日历返回时已经收盘，或页面已隐藏，不能重启轮询', async (t) => {
  let resolve
  const { calls, polling, until } = setup(t, '2026-12-17T14:59:59',
    () => new Promise((done) => { resolve = done }))
  const pending = polling.schedule(true)
  await until('2026-12-17T15:00:00')
  resolve(true)
  await pending
  await until('2026-12-18T09:15:00')
  polling.pause()
  resolve(true)
  await until('2026-12-18T09:16:00')
  assert.equal(calls.refresh, 0)
  assert.equal(calls.calendar, 2)
})

test('日历故障只在盘中降级，登录失效停止轮询', async (t) => {
  const { calls, polling, until } = setup(t, '2026-12-17T10:00:00', async () => {
    throw new Error(calls.calendar === 1 ? 'unavailable' : 'expired')
  })
  await polling.schedule(true)
  await until('2026-12-17T10:00:30')
  assert.equal(calls.calendar, 1)
  assert.equal(calls.refresh, 2)
  await until('2026-12-17T10:05:00')
  await until('2026-12-17T10:06:00')
  assert.equal(calls.expired, 1)
  assert.equal(calls.refresh, 2)
})
