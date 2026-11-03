<template>
  <div class="layout">
    <aside class="sidebar">
      <div class="brand">项目评分系统</div>
      <nav>
        <router-link
          v-for="m in menus"
          :key="m.path"
          :to="m.path"
          class="menu-item"
          active-class="active"
        >{{ m.label }}</router-link>
      </nav>
    </aside>

    <div class="main">
      <header class="topbar">
        <span class="text-muted">当前角色：{{ roleText }}</span>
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
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../store/user.js'

const props = defineProps({
  menus: { type: Array, required: true }, // [{label, path}]
})

const router = useRouter()
const user = useUserStore()
const roleText = computed(() => (user.role === 'admin' ? '管理员' : '普通用户'))
const userName = computed(() => user.currentUser?.username || '')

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
.topbar-right { display: flex; align-items: center; gap: 12px; }
.content { padding: 20px; flex: 1; }
</style>
