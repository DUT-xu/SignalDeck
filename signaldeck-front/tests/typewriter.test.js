import { readAnalysis } from '../src/analysisStream.ts'
import test from 'node:test'
import assert from 'node:assert/strict'
import { effectScope } from 'vue'
import { useTypewriter } from '../src/useTypewriter.ts'

function setup(t) {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const scope = effectScope()
  t.after(() => scope.stop())
  const done = t.mock.fn()
  const writer = scope.run(() => useTypewriter(done))
  writer.reset()
  return { writer, done, scope, tick: () => t.mock.timers.tick(25) }
}

test('核验中止时保留已放行章节，不展示结束事件之后的内容，重试清空', async t => {
  const { writer, done } = setup(t)
  const section = '【核心判断】保留已审核内容。'
  for (const event of ['fallback', 'failure']) {
    writer.reset()
    const stream = new Response(
      'event:delta\ndata:' + JSON.stringify(section) + '\n\nevent:' + event +
      '\ndata:未通过\n\nevent:delta\ndata:"不可展示"\n\n',
      { headers: { 'Content-Type': 'text/event-stream' } })
    await readAnalysis(stream, (type, value) => {
      if (type === 'delta') writer.append(value)
      if (type === event) {
        writer.skip()
        writer.stop()
      }
    })
    assert.equal(writer.text.value, section)
    assert.equal(done.mock.callCount(), 0)
    writer.reset()
    assert.equal(writer.text.value, '')
  }
})

test('网络结束后排空文字并且只完成一次，保留完整表情', t => {
  const { writer, done, tick } = setup(t)
  writer.append('📈')
  writer.append('上涨')
  writer.finish()
  tick()
  assert.equal(writer.text.value, '📈')
  assert.equal(done.mock.callCount(), 0)
  tick()
  tick()
  writer.finish()
  assert.equal(writer.text.value, '📈上涨')
  assert.equal(done.mock.callCount(), 1)
})

test('跳过动画后立即显示后续分片，重置后恢复动画', t => {
  const { writer, done, tick } = setup(t)
  writer.append('量价')
  writer.skip()
  writer.append('关系')
  assert.equal(writer.text.value, '量价关系')
  assert.equal(writer.canSkip.value, false)
  assert.equal(done.mock.callCount(), 0)
  writer.finish()
  writer.reset()
  writer.append('新'.repeat(100))
  tick()
  assert.equal(writer.text.value, '新新新')
  writer.finish()
  writer.skip()
  tick()
  assert.equal(done.mock.callCount(), 2)
})

test('停止、切换标的和卸载不会串文或错误完成', t => {
  const { writer, done, tick, scope } = setup(t)
  writer.append('第一只')
  tick()
  writer.stop()
  writer.append('迟到')
  tick()
  assert.equal(writer.text.value, '第')
  writer.reset()
  writer.append('第二只')
  writer.reset()
  writer.append('新代码')
  writer.finish()
  tick()
  scope.stop()
  tick()
  assert.equal(writer.text.value, '新')
  assert.equal(done.mock.callCount(), 0)
})

test('系统减少动态效果时直接显示', t => {
  const { writer, done } = setup(t)
  globalThis.matchMedia = () => ({ matches: true })
  t.after(() => { delete globalThis.matchMedia })
  writer.reset()
  writer.append('完整内容')
  assert.equal(writer.text.value, '完整内容')
  assert.equal(writer.canSkip.value, false)
  writer.finish()
  assert.equal(done.mock.callCount(), 1)
})
