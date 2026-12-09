import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '../store/user.js'
import { readStoredUser } from '../store/user.js'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/Login.vue'), meta: { public: true } },
  { path: '/', redirect: () => {
      // 经 readStoredUser 安全解析：localStorage 脏数据时按未登录回工作台选择页，不白屏
      const stored = readStoredUser()
      const role = (stored?.role || '').toLowerCase()
      return role === 'teacher' ? '/teacher/projects' : '/student/score'
  } },
  { path: '/teacher/projects', component: () => import('../views/teacher/Projects.vue'), meta: { role: 'teacher' } },
  { path: '/teacher/review',    component: () => import('../views/teacher/ReviewQueue.vue'), meta: { role: 'teacher' } },
  { path: '/teacher/result',    component: () => import('../views/teacher/Result.vue'),    meta: { role: 'teacher' } },
  { path: '/teacher/students',     component: () => import('../views/teacher/Users.vue'),     meta: { role: 'teacher' } },
  { path: '/teacher/teachers',    component: () => import('../views/teacher/Admins.vue'),    meta: { role: 'teacher', admin: true } },
  { path: '/student/score',      component: () => import('../views/student/Score.vue'),      meta: { role: 'student' } },
  { path: '/student/projects',   component: () => import('../views/student/Projects.vue'),   meta: { role: 'student' } },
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
  // 教师账号管理页仅管理员可见（v1.26；真实权限仍由后端 requireAdmin 判定）
  if (to.meta.admin && user.currentUser?.admin !== true) {
    return '/teacher/projects'
  }
  return true
})

export default router
