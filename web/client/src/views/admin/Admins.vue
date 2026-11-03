<template>
  <AppLayout :menus="menus">
    <div class="page-title">管理员账号</div>

    <div class="card">
      <div class="create-head">
        <span class="create-title">创建管理员</span>
        <span class="text-muted">需先以初始管理员登录，才能新增管理员账号</span>
      </div>
      <div class="create-row">
        <input v-model.trim="form.username" class="input" placeholder="账号（最多 20 字符）" maxlength="20" />
        <input v-model="form.password" type="password" class="input" placeholder="密码（4~20 字符）" maxlength="20" />
        <button class="btn btn-primary" :disabled="loading" @click="onCreate">
          {{ loading ? '创建中…' : '创建' }}
        </button>
      </div>
    </div>

    <div class="card">
      <table class="table">
        <thead>
          <tr>
            <th>账号</th>
            <th>展示名</th>
            <th>角色</th>
            <th>创建时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="u in admins" :key="u.id">
            <td>{{ u.username }}</td>
            <td>{{ u.name }}</td>
            <td>{{ (u.role || '').toLowerCase() === 'admin' ? '管理员' : '普通用户' }}</td>
            <td class="text-muted">{{ fmtTime(u.createdAt) }}</td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!admins.length" text="暂无管理员" />
    </div>
  </AppLayout>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import EmptyState from '../../components/EmptyState.vue'
import { api } from '../../api/index.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目管理', path: '/admin/projects' },
  { label: '项目结果', path: '/admin/result' },
  { label: '全员得分', path: '/admin/users' },
  { label: '管理员账号', path: '/admin/admins' },
]

const admins = ref([])
const loading = ref(false)
const form = reactive({ username: '', password: '' })

onMounted(load)

async function load() {
  try {
    admins.value = await api.listAdmins()
  } catch (e) {
    toast(e.message || '加载失败', 'error')
  }
}

async function onCreate() {
  const username = form.username
  const password = form.password
  if (!username || !password) {
    toast('请输入账号和密码', 'error')
    return
  }
  if (username.length > 20) {
    toast('账号最多 20 个字符', 'error')
    return
  }
  if (password.length < 4 || password.length > 20) {
    toast('密码长度需为 4~20 个字符', 'error')
    return
  }
  loading.value = true
  try {
    await api.createAdmin({ username, password })
    toast('管理员创建成功')
    form.username = ''
    form.password = ''
    await load()
  } catch (e) {
    toast(e.message || '创建失败', 'error')
  } finally {
    loading.value = false
  }
}

function fmtTime(t) {
  return t ? t.replace('T', ' ').slice(0, 16) : '—'
}
</script>

<style scoped>
.create-head { display: flex; align-items: baseline; gap: 10px; margin-bottom: 12px; }
.create-title { font-size: 15px; font-weight: 600; }
.create-row { display: flex; gap: 10px; }
.create-row .input { flex: 1; }
</style>
