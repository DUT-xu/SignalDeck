import test from 'node:test'
import assert from 'node:assert/strict'
import { reportSections } from '../src/analysisReport.ts'

test('报告按模型顺序分节，跨周期比较和负数小数保持完整', () => {
  const parts = reportSections('【核心判断】趋势分化。\n\n【趋势与动能】日线：DIF(-4.31)。周线偏强；月线待确认。日线与周线分化。')
  assert.deepEqual(parts.map(p => p.title), ['核心判断', '趋势与动能'])
  assert.deepEqual(parts[1].lines, [
    { label: '日线', text: 'DIF(-4.31)。' },
    { label: '周线', text: '偏强；' },
    { label: '月线', text: '待确认。' },
    { text: '日线与周线分化。' },
  ])
})

test('区间、观察条件和风险独立排版，保留情景内的失效条件', () => {
  const parts = reportSections('【量价与关键区间】上方压力1533-1535；下方支撑1500。' +
    '【观察建议】上行情景：放量突破；缩量需警惕。下行情景: 跌破支撑。【风险与局限】样本不足。指标滞后。')
  assert.deepEqual(parts[0].lines.map(l => l.label), ['上方压力', '下方支撑'])
  assert.deepEqual(parts[1].lines, [
    { label: '上行情景', text: '放量突破；缩量需警惕。' },
    { label: '下行情景', text: '跌破支撑。' },
  ])
  assert.equal(parts[2].lines.length, 2)
})

test('标题跨片段不闪现，停止后保留残余文字，非模板回复按纯文本保留', () => {
  const start = '【核心判断】观察。'
  for (const tail of ['【', '【量价与', '【量价与关键区间']) {
    assert.deepEqual(reportSections(start + tail, true), reportSections(start))
    assert.equal(reportSections(start + tail)[0].lines[0].text, '观察。' + tail)
  }
  assert.equal(reportSections(start + '【量价与关键区间】', true)[1].title, '量价与关键区间')
  const text = '【其他说明】<b>暂无数据</b>'
  assert.deepEqual(reportSections(text, true), [{ title: '', lines: [{ text }] }])
})
