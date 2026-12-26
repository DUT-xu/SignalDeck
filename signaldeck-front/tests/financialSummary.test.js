import test from 'node:test'
import assert from 'node:assert/strict'
import { financialSummary } from '../src/financialSummary.ts'

test('同行相对领先仍如实显示负增长，零现金流不丢失', () => {
  const result = financialSummary({revenue:-5,profit:null,roe:10,debt:25,cashRatio:0,notes:['扭亏']},
    {revenue:-10,profit:-8,roe:5,debt:40})
  assert.equal(result.strengths.length,2)
  assert.deepEqual(result.risks,['扭亏','营收同比下降 5.00%','经营现金流净额低于同期净利润'])
})

test('不可比项不推断增长或风险', () => {
  const result = financialSummary({revenue:5,profit:null,roe:-1,debt:20,cashRatio:null,notes:[]},
    {revenue:1,profit:-10,roe:-2,debt:20})
  assert.deepEqual(result.strengths,['营收同比增长 5.00%，增速高于行业中位数'])
  assert.deepEqual(result.risks,[])
})
