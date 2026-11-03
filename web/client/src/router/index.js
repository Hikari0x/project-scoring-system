import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '../store/user.js'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/Login.vue'), meta: { public: true } },
  { path: '/', redirect: () => {
      const raw = localStorage.getItem('ps_current_user')
      const role = raw ? (JSON.parse(raw).role || '').toLowerCase() : null
      return role === 'admin' ? '/admin/projects' : '/user/score'
  } },
  { path: '/admin/projects', component: () => import('../views/admin/Projects.vue'), meta: { role: 'admin' } },
  { path: '/admin/result',    component: () => import('../views/admin/Result.vue'),    meta: { role: 'admin' } },
  { path: '/admin/users',     component: () => import('../views/admin/Users.vue'),     meta: { role: 'admin' } },
  { path: '/admin/admins',    component: () => import('../views/admin/Admins.vue'),    meta: { role: 'admin' } },
  { path: '/user/score',      component: () => import('../views/user/Score.vue'),      meta: { role: 'user' } },
  { path: '/user/mine',       component: () => import('../views/user/Mine.vue'),       meta: { role: 'user' } },
  { path: '/:pathMatch(.*)*', redirect: '/login' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 全局路由守卫：未登录跳登录；角色不匹配跳回自己工作台
router.beforeEach((to) => {
  const user = useUserStore()
  if (to.meta.public) return true
  if (!user.isLogin) return { name: 'login' }
  if (to.meta.role && to.meta.role !== user.role) {
    return user.role === 'admin' ? '/admin/projects' : '/user/score'
  }
  return true
})

export default router
