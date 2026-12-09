// 双向评分核心纯函数（维度加权版，与后端 ScoreCalculator 完全对齐）
// 公式：S = round(Σ(vᵢ×wᵢ)/100, 1) ; F = round(ΣSⱼ/n, 1) ; u = max(0, 100 − |Sᵢ − F|) ; 累计 = round(Σuⱼ/m, 1)

/** 保留 n 位小数（四舍五入，规避浮点误差用 ×10^n 再取整） */
function round(num, precision = 1) {
  const m = 10 ** precision
  return Math.round((num + Number.EPSILON) * m) / m
}

/**
 * 维度加权总分 S
 * @param {{value:number, weight:number}[]} items 维度分 0~100、权重百分比整数（合计 100）
 * @param {number} precision 小数位，默认 1
 * @returns {number|null} 空列表返回 null
 */
export function weightedTotal(items, precision = 1) {
  if (!Array.isArray(items) || items.length === 0) return null
  const sum = items.reduce((a, it) => a + it.value * it.weight, 0)
  return round(sum / 100, precision)
}

/**
 * 项目最终成绩 F
 * @param {number[]} scores 该项目所有用户的加权总分
 * @param {number} precision 小数位，默认 1
 * @returns {number|null} 无评分返回 null
 */
export function finalScore(scores, precision = 1) {
  if (!Array.isArray(scores) || scores.length === 0) return null
  const sum = scores.reduce((a, b) => a + b, 0)
  return round(sum / scores.length, precision)
}

/**
 * 用户对某项目的准确度 u
 * @param {number} myScore 该用户的评分
 * @param {number|null} f 项目最终成绩
 * @returns {number|null} f 为空返回 null
 */
export function userAccuracy(myScore, f) {
  if (f == null || typeof myScore !== 'number') return null
  return Math.max(0, 100 - Math.abs(myScore - f))
}

/**
 * 缺评评委的项目准确度（v1.27）：截止到期仍未评分的应评评委，该项目 u 记 0 分。
 * 与后端 ScoreCalculator.unscoredAccuracy() 对齐；鸿蒙端只展示后端下发值。
 * @returns {number} 恒为 0
 */
export function unscoredAccuracy() {
  return 0
}

/**
 * 用户累计准确度 = 参与的所有已结束项目 u 的均值
 * @param {number[]} uList 该用户在已结束项目上的准确度数组（含缺评的 0）
 * @param {number} precision 小数位，默认 1
 * @returns {number|null} 空列表返回 null
 */
export function cumulativeAccuracy(uList, precision = 1) {
  if (!Array.isArray(uList) || uList.length === 0) return null
  return round(uList.reduce((a, b) => a + b, 0) / uList.length, precision)
}

export { round }
