import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '../store/user.js'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/Login.vue'), meta: { public: true } },
  { path: '/', redirect: () => {
      const raw = localStorage.getItem('ps_current_user')
      const role = raw ? (JSON.parse(raw).role || '').toLowerCase() : null
      return role === 'teacher' ? '/teacher/projects' : '/student/score'
  } },
  { path: '/teacher/projects', component: () => import('../views/teacher/Projects.vue'), meta: { role: 'teacher' } },
  { path: '/teacher/result',    component: () => import('../views/teacher/Result.vue'),    meta: { role: 'teacher' } },
  { path: '/teacher/students',     component: () => import('../views/teacher/Users.vue'),     meta: { role: 'teacher' } },
  { path: '/teacher/teachers',    component: () => import('../views/teacher/Admins.vue'),    meta: { role: 'teacher' } },
  { path: '/student/score',      component: () => import('../views/student/Score.vue'),      meta: { role: 'student' } },
  { path: '/student/mine',       component: () => import('../views/student/Mine.vue'),       meta: { role: 'student' } },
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
    return user.role === 'teacher' ? '/teacher/projects' : '/student/score'
  }
  return true
})

export default router
