import assert from 'node:assert/strict'
import test from 'node:test'
import { previewIndexBoard } from '../src/indexBoard.ts'
import { indexGroups } from '../src/quotes.ts'

test('规模与特色指数模拟榜的成交额及涨跌幅排序，平盘单独统计', () => {
  for (const { items } of indexGroups.slice(1)) {
    for (const { code } of items) {
      const board = previewIndexBoard(code.slice(0, 6))
      assert.equal(board.total, board.up + board.flat + board.down)
      assert.ok(board.active.every((row,i,a) => row.thscode.startsWith('DEMO') &&
        row.turnover > 0 && (!i || a[i-1].turnover >= row.turnover)))
      assert.ok(board.gainers.every((row,i,a) => row.changePct > 0 && (!i || a[i-1].changePct >= row.changePct)))
      assert.ok(board.losers.every((row,i,a) => row.changePct < 0 && (!i || a[i-1].changePct <= row.changePct)))
    }
  }
})
