import { defineStore } from 'pinia'
import { api } from '../api/index.js'
import { useUserStore } from './user.js'

// 数据层：全部由后端接口驱动。
// - projects：后端已带派生字段（n、F、runStatus/runPort、templateItems、评测分等，角色裁剪由后端完成）
// - myScoreRows / mySummary：当前用户的“我的得分”
// - ranking：全员累计准确度排名（仅教师，后端 403 拦截）
// - projectScores：各项目评分明细缓存（教师项目结果页）
// - myProjectScores：我在各项目的维度打分（预填打分表单）
export const useDataStore = defineStore('data', {
  state: () => ({
    projects: [],
    templates: [],
    myScoreRows: [],
    mySummary: { count: 0, accuracy: null },
    ranking: [],
    projectScores: {}, // projectId -> ScoreView[]
    myProjectScores: {}, // projectId -> UserProjectRow | null
    loaded: false,
    initializing: false, // 首次 load 进行中（页面骨架/LoadingState 依据它区分“加载中”与“空数据”）
  }),
  getters: {
    // 项目列表（后端已带 n、F、runStatus 等），直接返回
    projectsWithMeta: (s) => s.projects,

    // 某项目评分明细（教师查看），返回加权总分数组（分布图用）
    scoresOfProject: (s) => (projectId) =>
      (s.projectScores[projectId] || []).map((r) => r.totalScore),

    // 当前用户对某项目的加权总分
    myScoreOf: (s) => (projectId) => {
      const row = s.myScoreRows.find((r) => r.projectId === projectId)
      return row ? row.myTotal : null
    },

    // 当前用户对某项目的维度明细（未打分或未加载返回 null）
    myItemsOf: (s) => (projectId) => {
      const row = s.myProjectScores[projectId]
      return row ? row.items : null
    },
  },
  actions: {
    async load() {
      const user = useUserStore()
      this.initializing = true
      try {
        const [projects, me, templates] = await Promise.all([
          api.getProjects(),
          api.getMyScore(),
          api.getTemplates(),
        ])
        this.projects = projects
        this.myScoreRows = me.rows || []
        this.mySummary = me.summary || { count: 0, accuracy: null }
        this.templates = templates || []
        // 排名仅教师可见：学生后端返回 403，跳过
        if (user.role === 'teacher') {
          this.ranking = (await api.getRanking()) || []
        }
        this.loaded = true
      } finally {
        this.initializing = false
      }
    },

    // 提交打分/开启关闭/运行回收后局部刷新
    async refresh() {
      const user = useUserStore()
      const [projects, me] = await Promise.all([api.getProjects(), api.getMyScore()])
      this.projects = projects
      this.myScoreRows = me.rows || []
      this.mySummary = me.summary || { count: 0, accuracy: null }
      this.projectScores = {} // 评分变了，明细缓存失效
      this.myProjectScores = {} // 我的维度打分缓存失效（后续按需重取）
      if (user.role === 'teacher') {
        this.ranking = (await api.getRanking()) || []
      }
    },

    // 教师添加 Git 项目
    async importProject(payload) {
      const p = await api.importProject(payload)
      this.projects.push(p)
      return p
    },

    // 教师编辑项目资料（标题/描述/演示链接），成功后局部替换并整体刷新
    async updateProject(id, payload) {
      const p = await api.updateProject(id, payload)
      const i = this.projects.findIndex((x) => x.id === id)
      if (i >= 0) this.projects[i] = p
      await this.refresh()
      return p
    },

    // 教师内部评测（≥60 发布 / <60 驳回）
    async reviewProject(id, items, note) {
      const p = await api.reviewProject(id, { items, note })
      const i = this.projects.findIndex((x) => x.id === id)
      if (i >= 0) this.projects[i] = p
      return p
    },

    // 教师删除项目（非内置）：后端级联清理容器/镜像/源码/评分，成功后整体刷新
    async deleteProject(id) {
      await api.deleteProject(id)
      this.projects = this.projects.filter((x) => x.id !== id)
      await this.refresh()
    },

    async openScoring(id, deadline) {
      const p = await api.openScoring(id, deadline)
      if (p) {
        const i = this.projects.findIndex((x) => x.id === id)
        if (i >= 0) this.projects[i] = p
      }
      await this.refresh()
    },

    async closeScoring(id) {
      const p = await api.closeScoring(id)
      if (p) {
        const i = this.projects.findIndex((x) => x.id === id)
        if (i >= 0) this.projects[i] = p
      }
      await this.refresh()
    },

    // 沙箱运行 / 回收（打分与回收解耦）
    async runProject(id) {
      const p = await api.runProject(id)
      const i = this.projects.findIndex((x) => x.id === id)
      if (i >= 0) this.projects[i] = p
      return p
    },
    async stopProject(id) {
      const p = await api.stopProject(id)
      const i = this.projects.findIndex((x) => x.id === id)
      if (i >= 0) this.projects[i] = p
      return p
    },

    // 提交/更新维度打分，成功后刷新
    async submitScore({ projectId, items }) {
      await api.submitScore({ projectId, items })
      await this.refresh()
    },

    // 懒加载某项目评分明细（教师项目结果页）
    async ensureProjectScores(projectId) {
      if (this.projectScores[projectId]) return
      this.projectScores[projectId] = await api.getProjectScores(projectId)
    },

    // 懒加载我在某项目的维度打分（预填表单）
    async ensureMyScoreOfProject(projectId) {
      if (projectId in this.myProjectScores) return
      this.myProjectScores[projectId] = await api.getMyScoreOfProject(projectId)
    },
  },
})
