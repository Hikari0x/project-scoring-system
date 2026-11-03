<template>
  <div class="login-wrap">
    <div class="login-card">
      <div class="brand">项目评分系统</div>
      <div class="sub text-muted">{{ isRegister ? '注册新账号' : '登录' }}</div>

      <!-- 账号 / 密码（提示语即占位符：账号、密码） -->
      <div class="field">
        <label>账号</label>
        <input
          v-model.trim="form.username"
          class="input"
          placeholder="账号"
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

      <!-- 注册模式：确认密码 -->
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
        {{ loading ? (isRegister ? '注册中…' : '登录中…') : (isRegister ? '注 册' : '登 录') }}
      </button>

      <div class="switch">
        <span v-if="!isRegister">
          没有账号？<a class="link" @click="switchMode">立即注册</a>
        </span>
        <span v-else>
          已有账号？<a class="link" @click="switchMode">返回登录</a>
        </span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../store/user.js'
import { toast } from '../utils/toast.js'

const router = useRouter()
const user = useUserStore()
const loading = ref(false)
const isRegister = ref(false)
const form = reactive({ username: '', password: '', confirm: '' })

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
      u = await user.login({ username, password })
      toast('登录成功')
    }
    router.push((u.role || '').toLowerCase() === 'admin' ? '/admin/projects' : '/user/score')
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
  width: 380px; background: var(--card); border: 1px solid var(--border);
  border-radius: 12px; padding: 32px; box-shadow: 0 8px 24px rgba(0,0,0,.06);
}
.brand { font-size: 22px; font-weight: 700; text-align: center; }
.sub { text-align: center; margin: 6px 0 20px; }
.field { margin-bottom: 14px; }
.field label { display: block; font-size: 13px; color: var(--text-light); margin-bottom: 6px; }
.field-hint { font-size: 12px; color: var(--text-light); margin-top: 4px; }
.btn-block { width: 100%; margin-top: 8px; padding: 10px; }
.switch { margin-top: 14px; font-size: 13px; text-align: center; color: var(--text-light); }
.link { color: var(--primary); cursor: pointer; }
</style>
