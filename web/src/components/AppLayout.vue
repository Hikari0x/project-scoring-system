<template>
  <div class="layout">
    <aside class="sidebar" :class="{ open: menuOpen }">
      <div class="brand">项目评分系统</div>
      <nav>
        <router-link
          v-for="m in visibleMenus"
          :key="m.path"
          :to="m.path"
          class="menu-item"
          active-class="active"
          @click="menuOpen = false"
        >{{ m.label }}</router-link>
      </nav>
    </aside>
    <div v-if="menuOpen" class="sidebar-mask" @click="menuOpen = false"></div>

    <div class="main">
      <header class="topbar">
        <div class="topbar-left">
          <button class="menu-btn" aria-label="菜单" @click="menuOpen = !menuOpen">☰</button>
          <span class="text-muted role-text">当前角色：{{ roleText }}</span>
        </div>
        <div class="topbar-right">
          <span>{{ userName }}</span>
          <button class="btn btn-ghost" @click="logout">退出</button>
        </div>
      </header>
      <div class="content">
        <slot />
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../store/user.js'

const props = defineProps({
  menus: { type: Array, required: true }, // [{label, path}]
})

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const menuOpen = ref(false) // ≤1024px 时侧栏为抽屉，汉堡按钮开合
const roleText = computed(() => (user.role === 'teacher' ? '教师' : '学生'))
const userName = computed(() => user.currentUser?.username || '')
// 教师账号管理仅管理员可见（v1.26，体验层；后端 requireAdmin 才是权威）
const visibleMenus = computed(() =>
  user.currentUser?.admin === true
    ? props.menus
    : props.menus.filter((m) => m.path !== '/teacher/teachers')
)

// 路由切换后自动收起抽屉，避免遮住新页面内容
watch(() => route.path, () => {
  menuOpen.value = false
})

function logout() {
  user.logout()
  router.push('/login')
}
</script>

<style scoped>
.layout { display: flex; min-height: 100vh; }
.sidebar {
  width: 200px; background: #111827; color: #fff; padding: 16px 12px; flex-shrink: 0;
}
.brand { font-size: 16px; font-weight: 600; padding: 8px 12px 20px; }
.menu-item {
  display: block; padding: 10px 12px; margin-bottom: 4px; border-radius: var(--radius);
  color: #D1D5DB; font-size: 14px;
}
.menu-item:hover { background: #1F2937; color: #fff; }
.menu-item.active { background: var(--primary); color: #fff; }
.main { flex: 1; display: flex; flex-direction: column; min-width: 0; }
.topbar {
  height: 52px; background: var(--card); border-bottom: 1px solid var(--border);
  display: flex; align-items: center; justify-content: space-between; padding: 0 20px;
}
.topbar-left { display: flex; align-items: center; gap: 10px; min-width: 0; }
.topbar-right { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.content { padding: 20px; flex: 1; }
.menu-btn {
  display: none; border: 1px solid var(--border); background: var(--card); color: var(--text);
  border-radius: var(--radius); width: 34px; height: 34px; font-size: 16px; line-height: 1;
  cursor: pointer; align-items: center; justify-content: center; flex-shrink: 0;
}
.sidebar-mask { display: none; }

/* ≤1024px：侧栏转为覆盖式抽屉，顶栏出现汉堡按钮，内容占满宽度 */
@media (max-width: 1024px) {
  .sidebar {
    position: fixed; left: 0; top: 0; bottom: 0; z-index: 1001;
    transform: translateX(-100%); transition: transform .2s ease;
    box-shadow: none;
  }
  .sidebar.open { transform: translateX(0); box-shadow: 0 0 32px rgba(0,0,0,.3); }
  .sidebar-mask {
    display: block; position: fixed; inset: 0; z-index: 1000;
    background: rgba(0,0,0,.35);
  }
  .menu-btn { display: inline-flex; }
  .topbar { padding: 0 12px; }
  .content { padding: 12px; }
  .role-text { font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
}
</style>
