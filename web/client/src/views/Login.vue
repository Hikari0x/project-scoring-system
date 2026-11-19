<template>
  <div class="login-wrap">
    <div class="login-card">
      <div class="brand">项目评分系统</div>
      <div class="sub text-muted">高校项目评分 · 教师 / 学生双入口</div>

      <!-- 身份选择：教师 / 学生（决定进入哪个工作台） -->
      <div class="role-tabs" role="tablist">
        <button
          v-for="r in roles"
          :key="r.value"
          class="role-tab"
          :class="{ active: form.role === r.value }"
          :disabled="loading"
          @click="chooseRole(r.value)"
        >
          <span class="role-icon">{{ r.icon }}</span>
          <span class="role-name">{{ r.label }}</span>
          <span class="role-desc">{{ r.desc }}</span>
        </button>
      </div>

      <div class="sub text-muted role-tip">{{ isRegister ? '学生注册新账号' : roleLoginTip }}</div>

      <!-- 账号 / 密码（提示语即占位符：账号、密码） -->
      <div class="field">
        <label>账号</label>
        <input
          v-model.trim="form.username"
          class="input"
          :placeholder="form.role === 'TEACHER' ? '教师账号' : '学生账号'"
          maxlength="20"
          @keyup.enter="submit"
        />
        <div class="field-hint">最多 20 个字符</div>
      </div>
      <div class="field">
        <label>密码</label>
        <input
          v-model="form.password"
          type="password"
          class="input"
          placeholder="密码"
          maxlength="20"
          @keyup.enter="submit"
        />
        <div class="field-hint">4~20 个字符</div>
      </div>

      <!-- 学生注册模式：确认密码 -->
      <div class="field" v-if="isRegister">
        <label>确认密码</label>
        <input
          v-model="form.confirm"
          type="password"
          class="input"
          placeholder="再次输入密码"
          maxlength="20"
          @keyup.enter="submit"
        />
      </div>

      <button class="btn btn-primary btn-block" :disabled="loading" @click="submit">
        {{ loading ? (isRegister ? '注册中…' : '登录中…') : (isRegister ? '学生注册' : roleSubmitText) }}
      </button>

      <div class="switch">
        <template v-if="form.role === 'STUDENT'">
          <span v-if="!isRegister">
            还没有学生账号？<a class="link" @click="switchMode">立即注册</a>
          </span>
          <span v-else>
            已有账号？<a class="link" @click="switchMode">返回登录</a>
          </span>
        </template>
        <span v-else>教师账号由已有教师创建，如需开通请联系任课教师</span>
      </div>

      <div class="demo-tip text-muted">
        体验账号：教师 <code>lht / 123456</code>；学生 <code>demo01 ~ demo10 / 123456</code>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../store/user.js'
import { toast } from '../utils/toast.js'

const roles = [
  { value: 'TEACHER', label: '教师', icon: '师', desc: '发布项目 · 开启评分 · 查看结果' },
  { value: 'STUDENT', label: '学生', icon: '生', desc: '参与评分 · 查看我的得分' },
]

const router = useRouter()
const user = useUserStore()
const loading = ref(false)
const isRegister = ref(false)
const form = reactive({ role: 'STUDENT', username: '', password: '', confirm: '' })

const roleLoginTip = computed(() => (form.role === 'TEACHER' ? '教师登录' : '学生登录'))
const roleSubmitText = computed(() => (form.role === 'TEACHER' ? '教师登录' : '学生登录'))

function chooseRole(value) {
  if (form.role === value) return
  form.role = value
  isRegister.value = false
  form.confirm = ''
}

function switchMode() {
  isRegister.value = !isRegister.value
  form.confirm = ''
}

async function submit() {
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
    let u
    if (isRegister.value) {
      if (password !== form.confirm) {
        toast('两次输入的密码不一致', 'error')
        loading.value = false
        return
      }
      u = await user.register({ username, password })
      toast('注册成功，已自动登录')
    } else {
      // 带上所选身份：后端会校验与账号真实角色是否一致
      u = await user.login({ username, password, role: form.role })
      toast(`${form.role === 'TEACHER' ? '教师' : '学生'}登录成功`)
    }
    router.push((u.role || '').toLowerCase() === 'teacher' ? '/teacher/projects' : '/student/score')
  } catch (e) {
    toast(e.message || '操作失败', 'error')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-wrap { min-height: 100vh; display: flex; align-items: center; justify-content: center; }
.login-card {
  width: 420px; background: var(--card); border: 1px solid var(--border);
  border-radius: 12px; padding: 32px; box-shadow: 0 8px 24px rgba(0,0,0,.06);
}
.brand { font-size: 22px; font-weight: 700; text-align: center; }
.sub { text-align: center; margin: 6px 0 20px; }
.role-tabs { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.role-tab {
  display: flex; flex-direction: column; align-items: flex-start; gap: 2px;
  padding: 12px; border: 1px solid var(--border); border-radius: 10px;
  background: transparent; cursor: pointer; text-align: left; transition: all .15s;
}
.role-tab:hover:not(:disabled) { border-color: var(--primary); }
.role-tab.active {
  border-color: var(--primary); background: rgba(59, 130, 246, .08);
  box-shadow: 0 0 0 1px var(--primary) inset;
}
.role-tab:disabled { opacity: .6; cursor: not-allowed; }
.role-icon {
  width: 26px; height: 26px; border-radius: 50%; display: flex; align-items: center;
  justify-content: center; font-size: 13px; background: var(--primary); color: #fff;
}
.role-name { font-size: 15px; font-weight: 600; margin-top: 4px; }
.role-desc { font-size: 11px; color: var(--text-light); }
.role-tip { margin: 18px 0 14px; font-size: 13px; }
.field { margin-bottom: 14px; }
.field label { display: block; font-size: 13px; color: var(--text-light); margin-bottom: 6px; }
.field-hint { font-size: 12px; color: var(--text-light); margin-top: 4px; }
.btn-block { width: 100%; margin-top: 8px; padding: 10px; }
.switch { margin-top: 14px; font-size: 13px; text-align: center; color: var(--text-light); }
.link { color: var(--primary); cursor: pointer; }
.demo-tip { margin-top: 16px; font-size: 12px; text-align: center; line-height: 1.8; }
.demo-tip code { background: rgba(0,0,0,.06); padding: 1px 4px; border-radius: 4px; }
</style>
