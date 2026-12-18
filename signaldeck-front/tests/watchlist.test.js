import test from 'node:test'
import assert from 'node:assert/strict'
import { setImmediate } from 'node:timers/promises'
import { createRenderer } from 'vue'
import { useWatchlist } from '../src/useWatchlist.js'

const owner = '1987654321000000001'
const empty = { owner, initialized: false, items: [], version: 'v1' }

// 无 DOM 挂载组件，触发与真实页面相同的首次同步及卸载清理。
async function setup(t, local, responses) {
  const calls = []
  let expired = false
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    calls.push([url, options.body && JSON.parse(options.body)])
    return Response.json(responses.shift())
  })
  const renderer = createRenderer({ createComment: () => ({}), insert() {}, remove() {} })
  let model
  const app = renderer.createApp({
    setup() {
      model = useWatchlist({ id: owner }, 'sd.watch.' + owner, local, ['600519.SH'], () => { expired = true })
      return () => null
    },
  })
  app.mount({})
  t.after(() => app.unmount())
  await setImmediate()
  return { model, calls, expired }
}

test('跨多行排序只提交一次，置顶保留备注且阻止拖动跨组', async t => {
  const a = { thscode: '600519.SH', pinned: false, remark: '观察' }
  const b = { thscode: '300750.SZ', pinned: false }
  const c = { thscode: '600036.SH', pinned: false }
  const view = (version, items) => ({ code: 0, data: { owner, initialized: true, version, items } })
  const { model, calls } = await setup(t, null, [
    view('v1', [a, b, c]), view('v2', [b, c, a]), view('v3', [{ ...a, pinned: true }, b, c]),
  ])
  await model.reorder(a.thscode, 2)
  assert.deepEqual(calls[1], ['/api/watchlist/sort', { version: 'v1', codes: [b.thscode, c.thscode, a.thscode] }])
  await model.pin(a.thscode)
  assert.deepEqual(calls[2], ['/api/watchlist/edit', { version: 'v2', thscode: a.thscode, pinned: true, remark: '观察' }])
  await model.reorder(c.thscode, 0)
  await model.move(a.thscode, 1)
  assert.equal(calls.length, 3)
  assert.deepEqual(model.watched.value, [a.thscode, b.thscode, c.thscode])
})

test('首次同步导入旧代码并去重，保留精确账号 ID', async t => {
  const { model, calls } = await setup(t, ['600519', '600519.SH'], [
    { code: 0, data: empty },
    { code: 0, data: { ...empty, initialized: true, version: 'v2', items: [{ thscode: '600519.SH' }] } },
  ])
  assert.deepEqual(calls[1], ['/api/watchlist/import', { version: 'v1', codes: ['600519.SH'] }])
  assert.deepEqual(model.watched.value, ['600519.SH'])
})

test('空账号不导入示例，已清空的账号不重复导入旧列表', async t => {
  for (const initialized of [true, false]) {
    const { model, calls } = await setup(t, initialized ? ['600519'] : null, [
      { code: 0, data: { ...empty, initialized } },
    ])
    assert.equal(calls.length, 1)
    assert.deepEqual(model.watched.value, [])
  }
})

test('检测到会话换号时退出，不发送本地列表', async t => {
  const { calls, expired } = await setup(t, ['600519'], [
    { code: 0, data: { ...empty, owner: '2' } },
  ])
  assert.equal(calls.length, 1)
  assert.equal(expired, true)
})

test('提交冲突时刷新服务端列表，保留其他设备的改动', async t => {
  const { model } = await setup(t, null, [
    { code: 0, data: empty },
    { code: 40900 },
    { code: 0, data: { ...empty, initialized: true, version: 'v2', items: [{ thscode: '000001.SZ' }] } },
  ])
  assert.equal(await model.toggle({ code: '600519.SH' }), false)
  assert.deepEqual(model.watched.value, ['000001.SZ'])
  assert.match(model.watchError.value, /其他设备/)
})
