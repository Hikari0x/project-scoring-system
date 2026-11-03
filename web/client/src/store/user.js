import { defineStore } from 'pinia'
import { api, setToken } from '../api/index.js'

// 登录态：当前用户 + JWT，持久化到 localStorage
export const useUserStore = defineStore('user', {
  state: () => ({
    currentUser: JSON.parse(localStorage.getItem('ps_current_user') || 'null'),
  }),
  getters: {
    isLogin: (s) => !!s.currentUser,
    // 统一转小写：后端返回大写（ADMIN/USER），前端按小写比较
    role: (s) => (s.currentUser?.role || '').toLowerCase() || null,
  },
  actions: {
    // 登录：账号 + 密码，角色由后端账号决定
    async login({ username, password }) {
      const data = await api.login({ username, password })
      setToken(data.token)
      this.currentUser = data.user
      localStorage.setItem('ps_current_user', JSON.stringify(data.user))
      return data.user
    },
    // 用户自助注册（登录页）：注册成功即登录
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
    },
  },
})
