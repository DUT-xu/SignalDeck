import test from 'node:test'
import assert from 'node:assert/strict'
import { readAnalysis } from '../src/analysisStream.ts'

function stream(body) {
  const bytes = new TextEncoder().encode(body)
  return new Response(new ReadableStream({
    start(controller) {
      for (const byte of bytes) controller.enqueue(Uint8Array.of(byte))
      controller.close()
    },
  }), { headers: { 'Content-Type': 'text/event-stream;charset=utf-8' } })
}

test('板块解读降级时保留规则提示并正常结束', async () => {
  const events = []
  await readAnalysis(stream('event:fallback\ndata: 请查看评分依据和风险提示。\n\n'), (...args) => events.push(args))
  assert.deepEqual(events, [['fallback', '请查看评分依据和风险提示。']])
})

test('SSE 按字节拆分后保留中文、换行和指标对象', async () => {
  const events = []
  await readAnalysis(stream('event:facts\r\ndata: {"日线":{}}\r\n\r\nevent:delta\ndata: "均线\\n量价"\n\nevent:done\ndata: 完成\n\n'),
    (...args) => events.push(args))
  assert.deepEqual(events, [['facts', { 日线: {} }], ['delta', '均线\n量价'], ['done', '完成']])
})

test('图表事件按 JSON 解析，保留分片输出', async () => {
  const events = []
  await readAnalysis(stream('event:charts\ndata: {"日线":[{"close":12}]}\n\nevent:delta\ndata: "解读"\n\nevent:done\ndata: 完成\n\n'),
    (...args) => events.push(args))
  assert.deepEqual(events, [['charts', { 日线: [{ close: 12 }] }], ['delta', '解读'], ['done', '完成']])
})

test('预设校验失败和分片拒答只触发引导，不输出拒答片段或已完成', async () => {
  for (const body of [
    'event:unsupported\ndata: 请选择方向\n\n',
    'event:delta\ndata: "请围绕该股票"\n\nevent:delta\ndata: "的技术面提问。"\n\nevent:done\ndata: 完成\n\n',
  ]) {
    const events = []
    await readAnalysis(stream(body), e => events.push(e))
    assert.deepEqual(events, ['unsupported'])
  }
})

test('相同开头的正常报告不会被当作拒答', async () => {
  let answer = ''
  await readAnalysis(stream('event:delta\ndata: "请"\n\nevent:delta\ndata: "注意风险。"\n\nevent:done\ndata: 完成\n\n'),
    (event, value) => { if (event === 'delta') answer += value })
  assert.equal(answer, '请注意风险。')
})

test('会话过期、流中断和内容拦截均不作为正常完成', async () => {
  await assert.rejects(readAnalysis(Response.json({ code: 40100 }), () => {}), /expired/)
  await assert.rejects(readAnalysis(stream('event:delta\ndata: "部分"\n\n'), () => {}), /incomplete/)
  const events = []
  await readAnalysis(stream('event:failure\ndata: 已停止\n\nevent:done\ndata: 完成\n\n'), e => events.push(e))
  assert.deepEqual(events, ['failure'])
})
