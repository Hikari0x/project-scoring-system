// 真实后端接口层：统一走 /api（开发环境由 Vite 代理到 Spring Boot :8180）。
// 所有请求自动携带 JWT（Authorization: Bearer <token>）。
// 响应统一为 { code, message, data }：code=0 成功；非 0 抛出 Error(message)。

const BASE = '/api'

let _token = localStorage.getItem('ps_token') || ''

export function setToken(token) {
  _token = token || ''
  if (_token) localStorage.setItem('ps_token', _token)
  else localStorage.removeItem('ps_token')
}

export function getToken() {
  return _token
}

// 401 统一处理回调：由 main.js 注入（避免 api ↔ router/store 循环依赖）。
// 登录/注册接口的 401 是业务错误（密码错/身份不符），由调用方展示，不走全局拦截。
let _onUnauthorized = null

export function setUnauthorizedHandler(fn) {
  _onUnauthorized = fn
}

const isAuthPath = (p) => p === '/login' || p === '/auth/register'

async function req(path, { method = 'GET', body } = {}) {
  const headers = { 'Content-Type': 'application/json' }
  if (_token) headers.Authorization = `Bearer ${_token}`

  let res
  try {
    res = await fetch(BASE + path, {
      method,
      headers,
      body: body ? JSON.stringify(body) : undefined,
    })
  } catch (e) {
    console.error('网络请求异常：', e)
    throw new Error('网络异常，请确认后端服务已启动（:8180）')
  }

  let json = null
  try {
    json = await res.json()
  } catch {
    /* 非 JSON 响应 */
  }
  if (!res.ok || !json || json.code !== 0) {
    // 业务接口 401 = 登录过期/令牌无效：全局登出并回登录页，用户不用停在页面里反复报错
    if (res.status === 401 && !isAuthPath(path) && _onUnauthorized) {
      _onUnauthorized()
    }
    const err = new Error(json?.message || `请求失败（HTTP ${res.status}）`)
    err.status = res.status
    throw err
  }
  return json.data
}

export const api = {
  // 认证
  login: (payload) => req('/login', { method: 'POST', body: payload }),
  register: (payload) => req('/auth/register', { method: 'POST', body: payload }),

  // 评分模板（打分表单渲染用）
  getTemplates: () => req('/templates'),

  // 项目
  getProjects: () => req('/projects'),
  // 添加 Git 项目（仅教师）：git 地址 + 标题/描述/演示链接 + 模板（可微调权重）
  importProject: (payload) => req('/teacher/projects/import', { method: 'POST', body: payload }),
  // 教师编辑项目资料：标题/描述/演示链接（不可运行项目的核心评分证据）
  updateProject: (id, payload) => req(`/teacher/projects/${id}`, { method: 'PATCH', body: payload }),
  // 项目 README 全文（Markdown 原文，前端渲染）
  getReadme: (id) => req(`/projects/${id}/readme`),
  // 教师内部评测：≥60 发布，<60 驳回
  reviewProject: (id, payload) => req(`/teacher/projects/${id}/review`, { method: 'POST', body: payload }),
  // 删除项目（归属人本人或管理员，非内置）：级联清理容器/镜像/本地源码与评分数据
  deleteProject: (id) => req(`/teacher/projects/${id}`, { method: 'DELETE' }),

  // ===== v1.22 学生提交项目与审核 =====
  // 学生提交自己的 Git 项目 → AWAITING_REVIEW
  submitStudentProject: (payload) => req('/student/projects/import', { method: 'POST', body: payload }),
  // 学生删除自己的项目
  deleteStudentProject: (id) => req(`/student/projects/${id}`, { method: 'DELETE' }),
  // 学生重新提交被驳回的项目
  resubmitProject: (id) => req(`/student/projects/${id}/resubmit`, { method: 'POST' }),
  // 教师对待审核项目打分（参考分，不阻断发布）
  auditScore: (id, payload) => req(`/projects/${id}/audit-score`, { method: 'POST', body: payload }),
  // 教师审核通过 / 驳回
  approveProject: (id) => req(`/projects/${id}/approve`, { method: 'POST' }),
  rejectProject: (id, reason) => req(`/projects/${id}/reject`, { method: 'POST', body: { reason } }),
  openScoring: (id, deadline) => req(`/projects/${id}/open`, { method: 'POST', body: { deadline } }),
  closeScoring: (id) => req(`/projects/${id}/close`, { method: 'POST' }),
  // 沙箱运行/回收（打分与回收解耦）
  runProject: (id) => req(`/projects/${id}/run`, { method: 'POST' }),
  stopProject: (id) => req(`/projects/${id}/stop`, { method: 'POST' }),
  getProjectScores: (projectId) => req(`/projects/${projectId}/scores`),
  // 我在此项目的评分（维度明细，预填打分表单）
  getMyScoreOfProject: (projectId) => req(`/projects/${projectId}/my-score`),

  // 评分（维度打分：后端按权重算总分）
  submitScore: ({ projectId, items }) =>
    req('/scores', { method: 'POST', body: { projectId, items } }),

  // 用户
  getRanking: () => req('/users/ranking'),
  getMyScore: () => req('/users/me/score'),
  listTeachers: () => req('/teacher/accounts'),
  createTeacher: (payload) => req('/teacher/accounts', { method: 'POST', body: payload }),
}
