<template>
  <AppLayout :menus="menus">
    <div class="page-title">我的项目</div>

    <div class="toolbar">
      <button class="btn btn-primary" @click="openSubmit">提交我的 Git 项目</button>
      <span class="text-muted hint">提交后进入待审核，由教师/管理员审核通过后进入正式评分列表；你只能删除自己提交的项目</span>
    </div>

    <div class="card">
      <template v-if="loaded">
        <div v-if="mine.length" class="list">
          <div v-for="p in mine" :key="p.id" class="item">
            <div class="item-head">
              <div class="item-title">{{ p.title }}</div>
              <StatusTag :status="p.status" />
              <span class="text-muted">（归属人：{{ p.publisherName || '—' }}）</span>
            </div>
            <div class="text-muted desc">{{ p.description }}</div>
            <div class="row" v-if="p.status === 'REJECTED' && p.reviewNote">
              <span class="label label-error">驳回原因：</span>
              <span class="error-text">{{ p.reviewNote }}</span>
            </div>
            <div class="row" v-if="p.status === 'AWAITING_REVIEW'">
              <span class="text-muted">等待教师审核；审核期间其他学生看不到该项目。</span>
            </div>
            <div class="row" v-if="p.status === 'PENDING' || p.status === 'SCORING' || p.status === 'FINISHED'">
              <span class="text-muted">已发布，可在「项目测试与评分」中查看与打分（含自评）。</span>
            </div>
            <div class="row ops">
              <button v-if="p.status === 'REJECTED'" class="btn btn-ghost" @click="onResubmit(p)">重新提交</button>
              <button v-if="p.demoUrl" class="btn btn-ghost" @click="openLink(p.demoUrl)">观看演示 ↗</button>
              <a v-if="repoLink(p)" class="link" :href="repoLink(p)" target="_blank" rel="noopener">仓库 ↗</a>
              <button class="btn btn-danger" @click="onDelete(p)">删除</button>
            </div>
          </div>
        </div>
        <EmptyState v-else text="你还没有提交项目" />
      </template>
      <ErrorState v-else-if="loadError" :text="loadError" @retry="load" />
      <LoadingState v-else text="正在加载我的项目…" />
    </div>

    <!-- 提交项目弹窗 -->
    <div class="modal-mask" v-if="showSubmit" @click.self="showSubmit = false">
      <div class="modal-card wide">
        <div class="modal-title">提交我的 Git 项目</div>
        <div class="field">
          <label>Git 仓库地址 *</label>
          <input
            v-model.trim="form.repoUrl"
            class="input"
            :class="{ 'input-error': errors.repoUrl }"
            placeholder="https://github.com/xxx/yyy.git 或 git@…"
            @input="errors.repoUrl = ''"
          />
          <div v-if="errors.repoUrl" class="field-error">{{ errors.repoUrl }}</div>
        </div>
        <div class="field">
          <label>项目标题（选填）</label>
          <input v-model.trim="form.title" class="input" placeholder="留空自动读取仓库名称" />
        </div>
        <div class="field">
          <label>项目描述（选填）</label>
          <textarea v-model.trim="form.description" class="input" rows="2" placeholder="留空自动读取 README 简介"></textarea>
        </div>
        <div class="field">
          <label>演示材料链接（选填）</label>
          <input
            v-model.trim="form.demoUrl"
            class="input"
            :class="{ 'input-error': errors.demoUrl }"
            placeholder="https:// 演示视频/截图页/发布页"
            @input="errors.demoUrl = ''"
          />
          <div v-if="errors.demoUrl" class="field-error">{{ errors.demoUrl }}</div>
        </div>
        <div class="field">
          <label>评分模板 *</label>
          <select
            v-model.number="form.templateId"
            class="input"
            :class="{ 'input-error': errors.templateId }"
            @change="onTemplateChange"
          >
            <option :value="null" disabled>请选择模板</option>
            <option v-for="t in templates" :key="t.id" :value="t.id">
              {{ t.name }}（{{ t.items.map((i) => `${i.dimensionName} ${i.weight}%`).join('、') }}）
            </option>
          </select>
          <div v-if="errors.templateId" class="field-error">{{ errors.templateId }}</div>
        </div>
        <div class="field" v-if="selectedTemplate">
          <label>维度权重（默认用模板权重；可微调，合计必须 100%）</label>
          <div v-for="item in selectedTemplate.items" :key="item.id" class="weight-row">
            <span class="weight-name">{{ item.dimensionName }}</span>
            <input v-model.number="weightForm[item.id]" type="number" class="input" min="0" max="100" />
            <span class="text-muted">%</span>
          </div>
          <div v-if="errors.weights" class="field-error">{{ errors.weights }}</div>
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="showSubmit = false">取消</button>
          <button class="btn btn-primary" :disabled="submitting" @click="doSubmit">
            {{ submitting ? '提交中…' : '提交审核' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 删除确认 -->
    <ConfirmDialog
      v-if="deleting"
      title="删除项目"
      :content="`确定删除「${deleting.title}」吗？将同时清理运行容器、本地源码与全部评分记录，操作不可恢复。`"
      ok-text="确认删除"
      :busy="deleteBusy"
      @confirm="doDelete"
      @cancel="deleting = null"
    />
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import ConfirmDialog from '../../components/ConfirmDialog.vue'
import { api } from '../../api/index.js'
import { useUserStore } from '../../store/user.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目测试与评分', path: '/student/score' },
  { label: '我的项目', path: '/student/projects' },
  { label: '我的得分', path: '/student/mine' },
]

const userStore = useUserStore()
const mine = ref([])
const loaded = ref(false)
const loadError = ref('')
const templates = ref([])

const showSubmit = ref(false)
const submitting = ref(false)
const form = reactive({ repoUrl: '', title: '', description: '', demoUrl: '', templateId: null })
const weightForm = reactive({})
const errors = reactive({ repoUrl: '', templateId: '', demoUrl: '', weights: '' })
const deleting = ref(null)
const deleteBusy = ref(false)

const selectedTemplate = computed(() => templates.value.find((t) => t.id === form.templateId) || null)
const weightSum = computed(() =>
  selectedTemplate.value
    ? selectedTemplate.value.items.reduce((s, i) => s + (Number(weightForm[i.id]) || 0), 0)
    : 0,
)

function repoLink(p) {
  if (!p.repoUrl || p.repoUrl.startsWith('builtin://')) return null
  return p.repoUrl
}
function openLink(url) {
  window.open(url, '_blank', 'noopener')
}

async function load() {
  loaded.value = false
  loadError.value = ''
  try {
    const [all, tpls] = await Promise.all([api.getProjects(), api.getTemplates()])
    // 后端已按可见性返回：学生见已发布 + 自己提交的项目；再按归属人过滤出「我的」
    mine.value = all.filter((p) => p.publisherId === userStore.currentUser?.id)
    templates.value = tpls || []
    loaded.value = true
  } catch (e) {
    loadError.value = e.message || '加载失败'
  }
}

function openSubmit() {
  Object.assign(form, { repoUrl: '', title: '', description: '', demoUrl: '', templateId: null })
  Object.keys(weightForm).forEach((k) => delete weightForm[k])
  Object.keys(errors).forEach((k) => (errors[k] = ''))
  showSubmit.value = true
}

function onTemplateChange() {
  const t = selectedTemplate.value
  if (t) t.items.forEach((i) => (weightForm[i.id] = i.weight))
}

async function doSubmit() {
  errors.repoUrl = ''
  errors.templateId = ''
  errors.demoUrl = ''
  errors.weights = ''
  if (!form.repoUrl) errors.repoUrl = '仓库地址必填'
  else if (!/^(https?:\/\/|git@|[\w./~-]+\/|\/|\.\/|~\/)/.test(form.repoUrl)) {
    errors.repoUrl = '格式不正确：应为 https://…、git@… 或本地路径'
  }
  if (!form.templateId) errors.templateId = '请选择评分模板'
  if (form.demoUrl && !/^https?:\/\//.test(form.demoUrl)) errors.demoUrl = '演示链接须以 http:// 或 https:// 开头'
  const custom = selectedTemplate.value && selectedTemplate.value.items.some(
    (i) => weightForm[i.id] !== i.weight,
  )
  if (custom && weightSum.value !== 100) errors.weights = `权重合计必须等于 100%（当前 ${weightSum.value}%）`
  if (errors.repoUrl || errors.templateId || errors.demoUrl || errors.weights) {
    toast('请按提示修正表单后再提交', 'error')
    return
  }
  submitting.value = true
  try {
    const weights = custom
      ? selectedTemplate.value.items.map((i) => ({ templateItemId: i.id, weight: weightForm[i.id] }))
      : null
    await api.submitStudentProject({
      repoUrl: form.repoUrl,
      title: form.title || null,
      description: form.description || null,
      demoUrl: form.demoUrl || null,
      templateId: form.templateId,
      weights,
    })
    toast('已提交，等待教师审核', 'success')
    showSubmit.value = false
    await load()
  } catch (e) {
    toast(e.message || '提交失败', 'error')
  } finally {
    submitting.value = false
  }
}

async function onResubmit(p) {
  try {
    await api.resubmitProject(p.id)
    toast('已重新提交，等待审核', 'success')
    await load()
  } catch (e) {
    toast(e.message || '重新提交失败', 'error')
  }
}

function onDelete(p) {
  deleting.value = p
}

async function doDelete() {
  if (!deleting.value) return
  deleteBusy.value = true
  try {
    await api.deleteStudentProject(deleting.value.id)
    toast('已删除', 'success')
    deleting.value = null
    await load()
  } catch (e) {
    toast(e.message || '删除失败', 'error')
  } finally {
    deleteBusy.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.hint { font-size: 13px; margin-left: 12px; }
.list { display: flex; flex-direction: column; gap: 14px; }
.item { border: 1px solid var(--border, #e5e7eb); border-radius: 10px; padding: 14px 16px; }
.item-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.item-title { font-weight: 600; font-size: 16px; }
.desc { margin: 8px 0; font-size: 13px; }
.row { display: flex; align-items: center; gap: 8px; margin-top: 6px; flex-wrap: wrap; font-size: 13px; }
.label { color: var(--muted, #6b7280); }
.label-error { color: #b91c1c; font-weight: 600; }
.error-text { color: #b91c1c; }
.ops { margin-top: 12px; }
.weight-row { display: flex; align-items: center; gap: 10px; margin: 6px 0; }
.weight-name { width: 140px; font-size: 13px; }
.modal-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 16px; }
</style>
