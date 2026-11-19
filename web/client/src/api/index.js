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
  } catch {
    throw new Error('网络异常，请确认后端服务已启动（:8180）')
  }

  let json = null
  try {
    json = await res.json()
  } catch {
    /* 非 JSON 响应 */
  }
  if (!res.ok || !json || json.code !== 0) {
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
  // 添加 Git 项目（仅教师）：git 地址 + 标题/描述 + 模板（可微调权重）
  importProject: (payload) => req('/teacher/projects/import', { method: 'POST', body: payload }),
  // 教师内部评测：≥60 发布，<60 驳回
  reviewProject: (id, payload) => req(`/teacher/projects/${id}/review`, { method: 'POST', body: payload }),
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
