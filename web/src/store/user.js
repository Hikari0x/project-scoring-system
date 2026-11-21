import { defineStore } from 'pinia'
import { api, setToken } from '../api/index.js'
import { useDataStore } from './data.js'

// 安全读取 localStorage 中的用户缓存：JSON 脏数据（被改写/残留非法内容）时清理并按未登录处理，
// 不让异常炸掉路由守卫或 store 初始化（那会直接白屏）
export function readStoredUser() {
  try {
    return JSON.parse(localStorage.getItem('ps_current_user') || 'null')
  } catch {
    localStorage.removeItem('ps_current_user')
    return null
  }
}

// 登录态：当前用户 + JWT，持久化到 localStorage
export const useUserStore = defineStore('user', {
  state: () => ({
    currentUser: readStoredUser(),
  }),
  getters: {
    isLogin: (s) => !!s.currentUser,
    // 统一转小写：后端返回大写（TEACHER/STUDENT），前端按小写 teacher/student 比较
    role: (s) => (s.currentUser?.role || '').toLowerCase() || null,
  },
  actions: {
    // 登录：账号 + 密码 + 所选身份（TEACHER/STUDENT），后端校验身份与账号角色一致
    async login({ username, password, role }) {
      const data = await api.login({ username, password, role })
      setToken(data.token)
      this.currentUser = data.user
      localStorage.setItem('ps_current_user', JSON.stringify(data.user))
      return data.user
    },
    // 学生自助注册（登录页）：注册成功即登录
    async register({ username, password }) {
      const data = await api.register({ username, password })
      setToken(data.token)
      this.currentUser = data.user
      localStorage.setItem('ps_current_user', JSON.stringify(data.user))
      return data.user
    },
    logout() {
      setToken('')
      this.currentUser = null
      localStorage.removeItem('ps_current_user')
      // 清掉上一账号的项目 / 我的得分 / 排名等缓存：否则换账号登录后 data store 的
      // loaded 仍为 true，各页面跳过加载直接展示上一个用户的隐私数据
      useDataStore().$reset()
    },
  },
})
