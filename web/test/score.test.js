import { test } from 'node:test'
import assert from 'node:assert/strict'
import { weightedTotal, finalScore, userAccuracy, cumulativeAccuracy, unscoredAccuracy, round } from '../src/lib/score.js'

// ---- weightedTotal：维度分 × 权重 / 100 ----
test('weightedTotal：通用Web模板示例 = 81.0', () => {
  // 功能90×30 + UI80×20 + 代码70×20 + 文档85×15 + 创新75×15 = 8100/100
  assert.equal(
    weightedTotal([
      { value: 90, weight: 30 },
      { value: 80, weight: 20 },
      { value: 70, weight: 20 },
      { value: 85, weight: 15 },
      { value: 75, weight: 15 },
    ]),
    81.0,
  )
})

test('weightedTotal：保留 1 位小数四舍五入', () => {
  assert.equal(
    weightedTotal([
      { value: 90, weight: 30 },
      { value: 91, weight: 20 },
      { value: 92, weight: 50 },
    ]),
    91.2,
  )
  assert.equal(
    weightedTotal([
      { value: 85, weight: 50 },
      { value: 86, weight: 50 },
    ]),
    85.5,
  )
})

test('weightedTotal：单维度', () => {
  assert.equal(weightedTotal([{ value: 60, weight: 100 }]), 60.0)
})

test('weightedTotal：空列表返回 null', () => {
  assert.equal(weightedTotal([]), null)
  assert.equal(weightedTotal(null), null)
})

test('finalScore：五条评分平均 86.0', () => {
  assert.equal(finalScore([85, 90, 80, 88, 87]), 86.0)
})

test('finalScore：保留 1 位小数四舍五入', () => {
  assert.equal(finalScore([85, 86, 87]), 86.0) // 258/3 = 86
  assert.equal(finalScore([90, 91]), 90.5) // 181/2 = 90.5
})

test('finalScore：无评分返回 null', () => {
  assert.equal(finalScore([]), null)
  assert.equal(finalScore(null), null)
})

test('finalScore：单条评分即该值', () => {
  assert.equal(finalScore([72]), 72.0)
})

test('userAccuracy：等于 F 得 100', () => {
  assert.equal(userAccuracy(86, 86.0), 100)
})

test('userAccuracy：偏离 1 得 99', () => {
  assert.equal(userAccuracy(85, 86.0), 99)
})

test('userAccuracy：偏离 4 得 96', () => {
  assert.equal(userAccuracy(90, 86.0), 96)
})

test('userAccuracy：偏离过大下限取 0', () => {
  // 相差超过 100 时，100−|sᵢ−F| 为负，被 max(0,·) 取 0
  assert.equal(userAccuracy(0, 101), 0)
  assert.equal(userAccuracy(-20, 80), 0)
})

test('userAccuracy：普通偏离示例', () => {
  assert.equal(userAccuracy(20, 86.0), 34) // 100−66
})

test('userAccuracy：F 为空返回 null', () => {
  assert.equal(userAccuracy(85, null), null)
})

test('cumulativeAccuracy：示例 99+97 平均 98.0', () => {
  assert.equal(cumulativeAccuracy([99, 97]), 98.0)
})

test('cumulativeAccuracy：空列表返回 null', () => {
  assert.equal(cumulativeAccuracy([]), null)
})

test('round：浮点误差稳健', () => {
  assert.equal(round(0.1 + 0.2, 1), 0.3)
  assert.equal(round(86.05, 1), 86.1)
})

// ---- v1.27 缺评扣分 ----
test('unscoredAccuracy：缺评评委项目 u 恒为 0', () => {
  assert.equal(unscoredAccuracy(), 0)
})

test('cumulativeAccuracy：缺评 u=0 计入累计拉低 99/97/98/0 → 73.5', () => {
  assert.equal(cumulativeAccuracy([99, 97, 98, unscoredAccuracy()]), 73.5)
})
