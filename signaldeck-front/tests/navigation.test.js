import test from 'node:test'
import assert from 'node:assert/strict'
import { useNavigation, tabs, insights } from '../src/useNavigation.ts'

function entry() {
  return {
    state: { other: 'preserved' },
    replaceState(next) { this.state = structuredClone(next) },
  }
}

const user = { id: '1987654321000000001' }

test('刷新恢复所有主页面和子栏目，不增加历史条目或覆盖其他状态', () => {
  const history = entry()
  const view = useNavigation(user, history)
  for (const name of [...tabs, '行情']) {
    view.tab.value = name
    assert.equal(useNavigation(user, history).tab.value, name)
  }
  view.tab.value = 'AI洞察'
  for (const name of insights) {
    view.insight.value = name
    assert.equal(useNavigation(user, history).insight.value, name)
  }
  view.tab.value = '资讯'
  for (const name of ['flash','watch','topics','moves','notices']) {
    view.channel.value = name
    assert.equal(useNavigation(user, history).channel.value, name)
  }
  assert.equal(history.state.other, 'preserved')
  assert.deepEqual(Object.keys(history.state.sdNavigation).sort(), ['channel','insight','scope','tab'])
})

test('历史条目、账号和访客互相隔离', () => {
  const first = entry()
  const second = entry()
  useNavigation(user, first).tab.value = '自选股'
  assert.equal(useNavigation(user, second).tab.value, '行情')
  assert.equal(useNavigation(null, first).tab.value, '行情')
  assert.equal(useNavigation({ id: '1987654321000000002' }, first).tab.value, '行情')
  useNavigation(null, second).tab.value = '资讯'
  assert.equal(useNavigation(null, second).tab.value, '资讯')
  assert.equal(useNavigation(user, second).tab.value, '行情')
  assert.equal(useNavigation(user, first).tab.value, '自选股')
})

test('异常位置回到默认页，禁写时仍能正常切换', () => {
  const history = entry()
  useNavigation(user, history).tab.value = 'AI洞察'
  Object.assign(history.state.sdNavigation, { tab: '其他', channel: [], insight: null })
  history.replaceState = () => { throw new Error('history disabled') }
  const view = useNavigation(user, history)
  assert.equal(view.tab.value, '行情')
  assert.equal(view.insight.value, '个股分析')
  assert.equal(view.channel.value, 'flash')
  view.tab.value = '自选股'
  assert.equal(view.tab.value, '自选股')
})
