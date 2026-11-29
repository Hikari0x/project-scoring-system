<template>
  <AppLayout :menus="menus">
    <div class="page-title">教师账号</div>

    <div class="card">
      <div class="create-head">
        <span class="create-title">创建教师</span>
        <span class="text-muted">需先以初始教师登录，才能新增教师账号</span>
      </div>
      <div class="create-row">
        <div class="create-field">
          <input
            v-model.trim="form.username"
            class="input"
            :class="{ 'input-error': errors.username }"
            placeholder="账号（最多 20 字符）"
            maxlength="20"
            @input="errors.username = ''"
            @keyup.enter="onCreate"
          />
          <div v-if="errors.username" class="field-error">{{ errors.username }}</div>
        </div>
        <div class="create-field">
          <input
            v-model="form.password"
            type="password"
            class="input"
            :class="{ 'input-error': errors.password }"
            placeholder="密码（4~20 字符）"
            maxlength="20"
            @input="errors.password = ''"
            @keyup.enter="onCreate"
          />
          <div v-if="errors.password" class="field-error">{{ errors.password }}</div>
        </div>
        <button class="btn btn-primary" :disabled="loading" @click="onCreate">
          {{ loading ? '创建中…' : '创建' }}
        </button>
      </div>
    </div>

    <div class="card">
      <template v-if="!listLoading">
        <div class="table-wrap">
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
        </div>
        <EmptyState v-if="!teachers.length" text="暂无教师" />
      </template>
      <LoadingState v-else text="正在加载教师列表…" />
    </div>
  </AppLayout>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../api/index.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目管理', path: '/teacher/projects' },
  { label: '待审核', path: '/teacher/review' },
  { label: '项目结果', path: '/teacher/result' },
  { label: '学生得分', path: '/teacher/students' },
  { label: '教师账号', path: '/teacher/teachers' },
]

const teachers = ref([])
const listLoading = ref(true)
const loading = ref(false)
const form = reactive({ username: '', password: '' })
// 内联字段错误：提交时填充，输入时清除
const errors = reactive({ username: '', password: '' })

onMounted(load)

async function load() {
  listLoading.value = true
  try {
    teachers.value = await api.listTeachers()
  } catch (e) {
    toast(e.message || '加载失败', 'error')
  } finally {
    listLoading.value = false
  }
}

async function onCreate() {
  if (loading.value) return
  errors.username = ''
  errors.password = ''
  if (!form.username) errors.username = '请输入账号'
  else if (form.username.length > 20) errors.username = '账号最多 20 个字符'
  if (!form.password) errors.password = '请输入密码'
  else if (form.password.length < 4 || form.password.length > 20) errors.password = '密码长度需为 4~20 个字符'
  if (errors.username || errors.password) {
    toast('请按提示修正表单后再提交', 'error')
    return
  }
  loading.value = true
  try {
    await api.createTeacher({ username: form.username, password: form.password })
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
.create-head { display: flex; align-items: baseline; gap: 10px; margin-bottom: 12px; flex-wrap: wrap; }
.create-title { font-size: 15px; font-weight: 600; }
.create-row { display: flex; gap: 10px; align-items: flex-start; }
.create-field { flex: 1; min-width: 0; }
.create-row .btn { flex-shrink: 0; }
@media (max-width: 1024px) {
  .create-row { flex-direction: column; }
}
</style>
