<template>
  <div class="api-tester">
    <div class="req-row">
      <select v-model="method" class="input method">
        <option>GET</option>
        <option>POST</option>
        <option>PUT</option>
        <option>PATCH</option>
        <option>DELETE</option>
      </select>
      <input
        v-model.trim="path"
        class="input path"
        placeholder="接口路径，如 /api/users（发送到沙箱代理）"
        @keyup.enter="send"
      />
      <button class="btn btn-primary" :disabled="sending || !path" @click="send">
        {{ sending ? '请求中…' : '发送' }}
      </button>
    </div>
    <textarea
      v-if="method !== 'GET' && method !== 'DELETE'"
      v-model="body"
      class="input body"
      rows="4"
      placeholder='请求体（JSON），如 {"username":"a","password":"b"}'
    ></textarea>
    <div v-if="result" class="result" :class="{ ok: result.ok }">
      <div class="status">HTTP {{ result.status }} · {{ result.time }}ms</div>
      <pre class="resp">{{ result.body }}</pre>
    </div>
  </div>
</template>

<script setup>
// 后端 API 项目（Spring Boot/Node/Python 等）的评分辅助工具：
// 经沙箱代理 /api/projects/{id}/run/** 直接发任意请求、看真实响应（代理已透传任意 method/body）。
// 该路径在 SecurityConfig 公开放行（浏览器直访沙箱），故无需携带 JWT。
import { ref } from 'vue'

const props = defineProps({
  projectId: { type: Number, required: true },
})

const method = ref('GET')
const path = ref('/')
const body = ref('')
const sending = ref(false)
const result = ref(null)

async function send() {
  if (!path.value.startsWith('/')) {
    result.value = { ok: false, status: '-', time: 0, body: '路径必须以 / 开头' }
    return
  }
  sending.value = true
  const started = performance.now()
  try {
    const options = { method: method.value }
    if (method.value !== 'GET' && method.value !== 'DELETE' && body.value.trim()) {
      options.body = body.value
      options.headers = { 'Content-Type': 'application/json' }
    }
    const res = await fetch(`/api/projects/${props.projectId}/run${path.value}`, options)
    let text = await res.text()
    try {
      text = JSON.stringify(JSON.parse(text), null, 2)
    } catch {
      /* 非 JSON 响应原样展示 */
    }
    result.value = {
      ok: res.ok,
      status: res.status,
      time: Math.round(performance.now() - started),
      body: text.length > 20000 ? text.slice(0, 20000) + '\n…（过长已截断）' : text,
    }
  } catch (e) {
    result.value = { ok: false, status: '-', time: 0, body: '请求失败：' + e.message }
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.api-tester { margin-top: 10px; }
.req-row { display: flex; gap: 8px; }
.method { width: 92px; }
.path { flex: 1; }
.body { margin-top: 8px; font-family: monospace; font-size: 12px; }
.result { margin-top: 10px; border-radius: 8px; background: #F9FAFB; padding: 10px 12px; }
.result.ok .status { color: #059669; }
.status { font-size: 13px; font-weight: 600; margin-bottom: 6px; color: #DC2626; }
.resp {
  margin: 0; max-height: 260px; overflow: auto; font-size: 12px; line-height: 1.5;
  white-space: pre-wrap; word-break: break-all; font-family: monospace;
}
</style>
