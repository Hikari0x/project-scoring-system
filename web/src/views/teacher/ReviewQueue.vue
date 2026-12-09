<template>
  <AppLayout :menus="menus">
    <div class="page-title">待审核项目</div>
    <div class="toolbar">
      <span class="text-muted hint">学生提交的项目在此审核：可逐维度打分（参考分，不阻断发布、不计 F），再通过或驳回</span>
      <button class="btn btn-ghost" @click="load">刷新</button>
    </div>

    <div class="card">
      <template v-if="loaded">
        <div v-if="queue.length" class="list">
          <div v-for="p in queue" :key="p.id" class="item">
            <div class="item-head">
              <div class="item-title">{{ p.title }}</div>
              <StatusTag :status="p.status" />
              <span class="text-muted">归属人：{{ p.publisherName || '—' }} · 提交于 {{ fmtDate(p.createdAt) }}</span>
            </div>
            <div class="text-muted desc">{{ p.description }}</div>
            <div class="row">
              <a v-if="repoLink(p)" class="link" :href="repoLink(p)" target="_blank" rel="noopener">仓库 ↗</a>
              <a v-if="p.demoUrl" class="link" :href="p.demoUrl" target="_blank" rel="noopener">演示 ↗</a>
              <button class="btn btn-ghost" @click="toggleReadme(p)">{{ readmeOpen[p.id] ? '收起说明' : '查看说明' }}</button>
            </div>
            <div v-if="readmeOpen[p.id]" class="readme-box">{{ readmeText[p.id] || '（暂无 README）' }}</div>

            <!-- 参考分打分 -->
            <div class="score-box">
              <div class="score-title">参考分（可选，打分不阻断发布，不计入 F）</div>
              <div v-for="item in p.templateItems" :key="item.id" class="dim-row">
                <span class="dim-name">{{ item.dimensionName }}<span class="text-muted">（权重 {{ item.weight }}%）</span></span>
                <input v-model.number="scoreForm[p.id][item.id]" type="number" class="input dim-input" min="0" max="100" placeholder="0~100" />
              </div>
              <div class="score-actions">
                <button class="btn btn-ghost" :disabled="scoreBusy[p.id]" @click="doScore(p)">
                  {{ scoreBusy[p.id] ? '保存中…' : '保存参考分' }}
                </button>
                <span v-if="p.reviewScore != null" class="text-muted">已存参考分：{{ p.reviewScore.toFixed(1) }}</span>
              </div>
            </div>

            <div class="row ops">
              <button class="btn btn-primary" :disabled="busy[p.id]" @click="doApprove(p)">通过并发布</button>
              <button class="btn btn-danger" :disabled="busy[p.id]" @click="openReject(p)">驳回</button>
            </div>
          </div>
        </div>
        <EmptyState v-else text="暂无待审核项目" />
      </template>
      <ErrorState v-else-if="loadError" :text="loadError" @retry="load" />
      <LoadingState v-else text="正在加载待审核列表…" />
    </div>

    <!-- 驳回原因弹窗 -->
    <div class="modal-mask" v-if="rejecting" @click.self="rejecting = null">
      <div class="modal-card">
        <div class="modal-title">驳回「{{ rejecting.title }}」</div>
        <div class="field">
          <label>驳回原因 *（学生可见，便于修改后重新提交）</label>
          <textarea v-model.trim="rejectReason" class="input" rows="3" maxlength="500" placeholder="请说明驳回原因" />
          <div v-if="rejectError" class="field-error">{{ rejectError }}</div>
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="rejecting = null">取消</button>
          <button class="btn btn-danger" :disabled="rejectBusy" @click="doReject">确认驳回</button>
        </div>
      </div>
    </div>
  </AppLayout>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { api } from '../../api/index.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目管理', path: '/teacher/projects' },
  { label: '待审核', path: '/teacher/review' },
  { label: '项目结果', path: '/teacher/result' },
  { label: '学生得分', path: '/teacher/students' },
  { label: '教师账号', path: '/teacher/teachers' },
]

const queue = ref([])
const loaded = ref(false)
const loadError = ref('')
const scoreForm = reactive({})
const scoreBusy = reactive({})
const busy = reactive({})
const readmeOpen = reactive({})
const readmeText = reactive({})
const rejecting = ref(null)
const rejectReason = ref('')
const rejectError = ref('')
const rejectBusy = ref(false)

function repoLink(p) {
  if (!p.repoUrl || p.repoUrl.startsWith('builtin://')) return null
  return p.repoUrl
}
function fmtDate(v) {
  if (!v) return '—'
  return String(v).replace('T', ' ').slice(0, 16)
}

async function load() {
  loaded.value = false
  loadError.value = ''
  try {
    const all = await api.getProjects()
    queue.value = (all || []).filter((p) => p.status === 'AWAITING_REVIEW')
    queue.value.forEach((p) => {
      if (!scoreForm[p.id]) scoreForm[p.id] = {}
      p.templateItems?.forEach((i) => {
        // 参考分是 0~100 的维度打分，不是权重；此前用 i.weight 预填会让不修改就直接保存得到 100 分。
        if (scoreForm[p.id][i.id] === undefined) scoreForm[p.id][i.id] = null
      })
    })
    loaded.value = true
  } catch (e) {
    loadError.value = e.message || '加载失败'
  }
}

async function doScore(p) {
  const items = (p.templateItems || []).map((i) => ({ projectTemplateItemId: i.id, value: scoreForm[p.id][i.id] }))
  if (items.some((i) => typeof i.value !== 'number' || Number.isNaN(i.value) || i.value < 0 || i.value > 100)) {
    toast('每个维度需为 0~100 的数字', 'error')
    return
  }
  scoreBusy[p.id] = true
  try {
    await api.auditScore(p.id, { items, note: '审核参考分' })
    toast('参考分已保存')
    await load()
  } catch (e) {
    toast(e.message || '保存失败', 'error')
  } finally {
    scoreBusy[p.id] = false
  }
}

async function doApprove(p) {
  busy[p.id] = true
  try {
    await api.approveProject(p.id)
    toast('已通过，项目进入正式评分列表')
    await load()
  } catch (e) {
    toast(e.message || '操作失败', 'error')
  } finally {
    busy[p.id] = false
  }
}

function openReject(p) {
  rejecting.value = p
  rejectReason.value = ''
  rejectError.value = ''
}

async function doReject() {
  if (!rejectReason.value) {
    rejectError.value = '请填写驳回原因'
    return
  }
  rejectBusy.value = true
  try {
    await api.rejectProject(rejecting.value.id, rejectReason.value)
    toast('已驳回，原因对学生可见')
    rejecting.value = null
    await load()
  } catch (e) {
    toast(e.message || '操作失败', 'error')
  } finally {
    rejectBusy.value = false
  }
}

async function toggleReadme(p) {
  readmeOpen[p.id] = !readmeOpen[p.id]
  if (readmeOpen[p.id] && readmeText[p.id] === undefined) {
    try {
      readmeText[p.id] = await api.getReadme(p.id)
    } catch {
      readmeText[p.id] = '（暂无 README）'
    }
  }
}

onMounted(load)
</script>

<style scoped>
.hint { font-size: 13px; }
.list { display: flex; flex-direction: column; gap: 16px; }
.item { border: 1px solid var(--border, #e5e7eb); border-radius: 10px; padding: 14px 16px; }
.item-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.item-title { font-weight: 600; font-size: 16px; }
.desc { margin: 8px 0; font-size: 13px; }
.row { display: flex; align-items: center; gap: 10px; margin-top: 8px; flex-wrap: wrap; font-size: 13px; }
.ops { margin-top: 12px; }
.readme-box { margin-top: 8px; padding: 10px 12px; background: #f9fafb; border-radius: 8px; font-size: 12px; max-height: 220px; overflow: auto; white-space: pre-wrap; }
.score-box { margin-top: 12px; padding: 12px 14px; background: #f9fafb; border-radius: 8px; }
.score-title { font-size: 13px; font-weight: 600; margin-bottom: 8px; }
.dim-row { display: flex; align-items: center; gap: 10px; margin-bottom: 6px; }
.dim-name { flex: 1; font-size: 13px; }
.dim-input { width: 100px; }
.score-actions { display: flex; align-items: center; gap: 12px; margin-top: 8px; }
.field { margin-bottom: 12px; }
.field label { display: block; font-size: 13px; margin-bottom: 6px; }
.modal-actions { display: flex; justify-content: flex-end; gap: 10px; }
</style>
