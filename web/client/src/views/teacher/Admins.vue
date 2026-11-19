<template>
  <AppLayout :menus="menus">
    <div class="page-title">教师账号</div>

    <div class="card">
      <div class="create-head">
        <span class="create-title">创建教师</span>
        <span class="text-muted">需先以初始教师登录，才能新增教师账号</span>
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
          <tr v-for="u in teachers" :key="u.id">
            <td>{{ u.username }}</td>
            <td>{{ u.name }}</td>
            <td>{{ (u.role || '').toLowerCase() === 'teacher' ? '教师' : '学生' }}</td>
            <td class="text-muted">{{ fmtTime(u.createdAt) }}</td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!teachers.length" text="暂无教师" />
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
  { label: '项目管理', path: '/teacher/projects' },
  { label: '项目结果', path: '/teacher/result' },
  { label: '学生得分', path: '/teacher/students' },
  { label: '教师账号', path: '/teacher/teachers' },
]

const teachers = ref([])
const loading = ref(false)
const form = reactive({ username: '', password: '' })

onMounted(load)

async function load() {
  try {
    teachers.value = await api.listTeachers()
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
    await api.createTeacher({ username, password })
    toast('教师创建成功')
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
