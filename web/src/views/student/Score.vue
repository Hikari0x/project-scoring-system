<template>
  <AppLayout :menus="menus">
    <div class="page-title">项目测试与评分</div>

    <!-- 测试列表：已发布项目均可运行沙箱测试 -->
    <template v-if="store.loaded">
    <div class="card item" v-for="p in publishedProjects" :key="p.id">
      <div class="item-head">
        <div class="item-title">{{ p.title }}</div>
        <StatusTag :status="p.status" />
        <span class="text-muted">（{{ p.n }} 人评分）</span>
      </div>
      <div class="text-muted desc">{{ p.description }}</div>
      <div class="row">
        <span class="label">项目最终成绩 F：</span>
        <span class="mono strong">{{ fmtF(p) }}</span>
        <span class="text-muted">{{ fHint(p) }}</span>
      </div>
      <div v-if="p.status === 'SCORING' && p.scoringDeadline" class="text-muted" style="font-size:13px">
        评分截止：{{ fmtDeadline(p.scoringDeadline) }}（到期自动结束）
      </div>
      <div class="row" v-if="p.demoUrl">
        <span class="label">演示材料：</span>
        <a class="link" :href="p.demoUrl" target="_blank" rel="noopener">观看演示 ↗</a>
      </div>
      <div class="row" v-if="repoLink(p)">
        <span class="label">远程仓库：</span>
        <a class="link" :href="repoLink(p)" target="_blank" rel="noopener">前往远程仓库浏览 ↗</a>
        <span class="text-muted">（在线浏览/云原生运行由远程仓库承担）</span>
      </div>
      <div class="row">
        <span class="label">沙箱：</span>
        <template v-if="p.runnable">
          <StatusTag :status="p.runStatus" />
          <button
            v-if="p.runStatus !== 'RUNNING' && p.runStatus !== 'STARTING'"
            class="btn btn-primary"
            :disabled="busy[p.id] || p.runStatus === 'STARTING'"
            @click="onRun(p)"
          >{{ busy[p.id] || p.runStatus === 'STARTING' ? '启动中…' : '运行测试' }}</button>
          <template v-if="p.runStatus === 'RUNNING'">
            <a class="btn btn-primary" :href="runUrl(p.id)" target="_blank" rel="noopener">打开沙箱</a>
            <button class="btn btn-ghost" :disabled="busy[p.id]" @click="onStop(p)">
              {{ busy[p.id] ? '回收中…' : '回收环境' }}
            </button>
            <button class="btn btn-ghost" @click="toggleTester(p)">
              {{ testerOpen[p.id] ? '收起接口测试' : '接口测试' }}
            </button>
          </template>
        </template>
        <span v-else class="text-muted not-runnable">
          本地暂不提供运行容器——Git 项目请通过「远程仓库」链接在线浏览与运行，并结合「项目说明」评分
        </span>
      </div>
      <div v-if="p.runnable && p.runStatus === 'RUNNING' && testerOpen[p.id]" class="tester-box">
        <div class="tester-title">接口测试（请求经沙箱代理直达被测项目，适合后端 API 类项目）</div>
        <ApiTester :project-id="p.id" />
      </div>

      <!-- 项目说明（README）：所有类型项目的核心评分材料，markdown 渲染 -->
      <div class="readme-row">
        <button class="btn btn-ghost" @click="toggleReadme(p)">
          {{ readmeState(p.id).open ? '收起项目说明' : '项目说明（README）' }}
        </button>
      </div>
      <div v-if="readmeState(p.id).open" class="readme-box">
        <div v-if="readmeState(p.id).loading" class="text-muted">加载中…</div>
        <div v-else-if="readmeState(p.id).html" class="markdown-body" v-html="readmeState(p.id).html"></div>
        <div v-else class="text-muted">该项目没有 README</div>
      </div>

      <!-- 评分表单：仅评分中项目 -->
      <div v-if="p.status === 'SCORING'" class="score-box">
        <div class="score-title">维度打分（加权总分由系统计算）</div>
        <div v-if="!scoring[p.id]" class="text-muted">加载中…</div>
        <template v-else>
          <div
            v-for="item in p.templateItems"
            :key="item.id"
            class="dim-row"
          >
            <span class="dim-name">{{ item.dimensionName }}<span class="text-muted">（权重 {{ item.weight }}%）</span></span>
            <input
              v-model.number="scoring[p.id].values[item.id]"
              type="number"
              class="input dim-input"
              :class="{ 'input-error': attempted[p.id] && invalidScore(scoring[p.id].values[item.id]) }"
              min="0"
              max="100"
              placeholder="0~100"
              @input="attempted[p.id] = false; clampInput(scoring[p.id].values, item.id)"
            />
          </div>
          <div v-if="attempted[p.id]" class="field-error">每个维度都需在 0~100 之间打分</div>
          <div class="score-actions">
            <span v-if="store.myScoreOf(p.id) != null" class="text-muted">
              我的加权总分 {{ store.myScoreOf(p.id).toFixed(1) }} 分<span v-if="p.F != null">，与当前 F 相差 {{ gapOf(p) }} 分（实时 u ≈ {{ accOf(p) }}）</span>
              （提交可更新）
            </span>
            <button
              class="btn btn-primary"
              :disabled="scoring[p.id].submitting"
              @click="onSubmit(p)"
            >{{ store.myScoreOf(p.id) != null ? '更新打分' : '提交打分' }}</button>
          </div>
        </template>
      </div>
    </div>
    </template>
    <ErrorState v-else-if="loadError" :text="loadError" @retry="reload" />
    <LoadingState v-else text="正在加载项目列表…" />
    <EmptyState v-if="store.loaded && !publishedProjects.length" text="暂无已发布的测试项目" />
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import ApiTester from '../../components/ApiTester.vue'
import { useDataStore } from '../../store/data.js'
import { api } from '../../api/index.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目测试与评分', path: '/student/score' },
  { label: '我的项目', path: '/student/projects' },
  { label: '我的得分', path: '/student/mine' },
]

const store = useDataStore()

// projectId -> { values: {itemId: number}, loading, submitting }
const scoring = reactive({})
const scoringState = (pid) => {
  if (!scoring[pid]) scoring[pid] = { values: {}, loading: false, submitting: false }
  return scoring[pid]
}

// projectId -> README 渲染状态（markdown → DOMPurify 消毒后 v-html）
const readmes = reactive({})
const readmeState = (pid) => {
  if (!readmes[pid]) readmes[pid] = { open: false, loading: false, html: null }
  return readmes[pid]
}

// projectId -> 接口测试面板开关（仅 RUNNING 的可运行项目）
const testerOpen = reactive({})

// projectId -> 沙箱启停防连点；attempted -> 提交过一次后对非法输入标红
const busy = reactive({})
const attempted = reactive({})

// v-model.number 输入非法内容会得到 ''：统一用 typeof 收紧判断
const invalidScore = (v) => typeof v !== 'number' || Number.isNaN(v) || v < 0 || v > 100

// 初始加载失败（如后端未启动）给出错误态 + 重试，避免 unhandled rejection 进 console
const loadError = ref('')
async function reload() {
  loadError.value = ''
  try {
    if (!store.loaded) await store.load()
  } catch (e) {
    loadError.value = e.message || '加载失败，请确认后端服务已启动（:8180）'
  }
}

onMounted(async () => {
  await reload()
  if (!store.loaded) return
  await prefillScoring()
  // 与教师端实时同步：每 10s 轮询（教师开启/关闭评分、截止自动结束后，学生端立即反映）
  pollTimer = setInterval(() => {
    if (!store.loaded) return
    store
      .refresh()
      .then(() => prefillScoring())
      .catch(() => {})
  }, 10000)
})
onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
let pollTimer = null

const publishedProjects = computed(() =>
  store.projects.filter((p) => ['PENDING', 'SCORING', 'FINISHED'].includes(p.status)),
)

const fmtF = (p) => (p.F == null ? '—' : p.F.toFixed(1))
const fHint = (p) => {
  if (p.status === 'PENDING') return '（待开启评分）'
  if (p.status === 'FINISHED') return '（评分已结束，数值已冻结）'
  return p.F == null ? '（评分中，提交打分后可查看实时 F）' : '（评分中，实时更新）'
}
// 我的总分与当前 F 的差距 / 实时准确度 u = max(0, 100 − |S − F|)
const gapOf = (p) => Math.abs(store.myScoreOf(p.id) - p.F).toFixed(1)
const accOf = (p) => Math.max(0, 100 - Math.abs(store.myScoreOf(p.id) - p.F)).toFixed(1)
// 后端 LocalDateTime 带微秒，页面只展示到分钟（YYYY-MM-DD HH:mm）
const fmtDeadline = (s) => (s ? String(s).replace('T', ' ').slice(0, 16) : '')
const runUrl = (id) => `/api/projects/${id}/run/`
// Git 导入项目的远程仓库跳转（https 地址才可点；内置项目 builtin:// 不展示）
const repoLink = (p) => (/^https?:\/\//.test(p.repoUrl || '') ? p.repoUrl : '')

// 输入即钳位到 0~100：min/max 属性只约束步进按钮，手输超界仍放行，这里兜底修正
function clampInput(values, itemId) {
  const v = values[itemId]
  if (typeof v !== 'number' || Number.isNaN(v)) return
  values[itemId] = Math.min(100, Math.max(0, v))
}

// 预填我已打的维度分
async function prefillScoring() {
  const scoringProjects = store.projects.filter((p) => p.status === 'SCORING')
  await Promise.all(
    scoringProjects.map(async (p) => {
      const st = scoringState(p.id)
      st.loading = true
      try {
        await store.ensureMyScoreOfProject(p.id)
        const mine = store.myItemsOf(p.id)
        p.templateItems.forEach((item) => {
          const found = mine?.find((m) => m.dimensionName === item.dimensionName)
          st.values[item.id] = found ? found.value : null
        })
      } finally {
        st.loading = false
      }
    }),
  )
}

async function onRun(p) {
  if (busy[p.id] || p.runStatus === 'STARTING') return
  busy[p.id] = true
  try {
    const updated = await store.runProject(p.id)
    toast(updated.runStatus === 'RUNNING' ? '沙箱已启动，可点击“打开沙箱”' : '沙箱启动中，请稍后刷新')
  } catch (e) {
    toast(e.message || '启动失败', 'error')
  } finally {
    busy[p.id] = false
  }
}
async function onStop(p) {
  if (busy[p.id]) return
  busy[p.id] = true
  try {
    await store.stopProject(p.id)
    toast('沙箱已回收')
  } catch (e) {
    toast(e.message || '回收失败', 'error')
  } finally {
    busy[p.id] = false
  }
}

// 展开/收起 README：首次展开时拉取并渲染（marked 解析 + DOMPurify 消毒，防仓库 README 内嵌脚本）
function toggleReadme(p) {
  const st = readmeState(p.id)
  st.open = !st.open
  if (st.open && st.html == null && !st.loading) {
    st.loading = true
    api
      .getReadme(p.id)
      .then((md) => {
        st.html = DOMPurify.sanitize(marked.parse(md || ''))
      })
      .catch(() => {
        st.html = ''
      })
      .finally(() => {
        st.loading = false
      })
  }
}

function toggleTester(p) {
  testerOpen[p.id] = !testerOpen[p.id]
}

async function onSubmit(p) {
  const st = scoringState(p.id)
  const items = p.templateItems.map((item) => ({
    projectTemplateItemId: item.id,
    value: st.values[item.id],
  }))
  // v-model.number 输入非法内容会得到 ''（空字符串绕过 == null 判断），必须 typeof 收紧
  if (items.some((it) => invalidScore(it.value))) {
    attempted[p.id] = true
    toast('每个维度都需在 0~100 之间打分', 'error')
    return
  }
  st.submitting = true
  try {
    await store.submitScore({ projectId: p.id, items })
    toast('打分成功')
  } catch (e) {
    toast(e.message || '提交失败', 'error')
  } finally {
    st.submitting = false
  }
}
</script>

<style scoped>
.item { margin-bottom: 14px; }
.item-head { display: flex; align-items: center; gap: 10px; }
.item-title { font-size: 16px; font-weight: 600; }
.desc { margin: 6px 0 10px; font-size: 14px; }
.row { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; font-size: 14px; flex-wrap: wrap; }
.label { color: var(--text-light); }
.strong { font-size: 18px; font-weight: 700; color: var(--primary); }
.link { color: var(--primary); text-decoration: none; }
.not-runnable { font-size: 13px; }
.tester-box { margin: 4px 0 10px; padding: 12px 14px; background: #F9FAFB; border-radius: 8px; }
.tester-title { font-size: 13px; color: var(--text-light); margin-bottom: 4px; }
.readme-row { margin-bottom: 8px; }
.readme-box {
  margin-bottom: 10px; padding: 12px 16px; background: #F9FAFB; border-radius: 8px;
  max-height: 420px; overflow: auto;
}
.score-box { margin-top: 12px; padding: 12px 14px; background: #F9FAFB; border-radius: 8px; }
.score-title { font-size: 14px; font-weight: 600; margin-bottom: 10px; }
.dim-row { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.dim-name { flex: 1; font-size: 14px; }
.dim-input { width: 120px; }
.score-actions { display: flex; align-items: center; gap: 12px; margin-top: 10px; flex-wrap: wrap; }

/* 响应式：窄屏标题/行内元素换行，不挤压 */
@media (max-width: 1024px) {
  .item-head { flex-wrap: wrap; }
  .row { gap: 6px; }
  .dim-row { flex-wrap: wrap; }
  .dim-input { width: 110px; }
  .score-actions { flex-direction: column; align-items: flex-start; gap: 8px; }
  .strong { font-size: 16px; }
}

/* README markdown 渲染基础排版 */
.markdown-body { font-size: 14px; line-height: 1.7; color: var(--text, #111827); }
.markdown-body :deep(h1) { font-size: 20px; margin: 14px 0 8px; }
.markdown-body :deep(h2) { font-size: 17px; margin: 12px 0 6px; }
.markdown-body :deep(h3) { font-size: 15px; margin: 10px 0 6px; }
.markdown-body :deep(p) { margin: 6px 0; }
.markdown-body :deep(ul), .markdown-body :deep(ol) { padding-left: 22px; margin: 6px 0; }
.markdown-body :deep(code) {
  background: #EEF2F7; padding: 1px 5px; border-radius: 4px;
  font-family: monospace; font-size: 12.5px;
}
.markdown-body :deep(pre) {
  background: #1F2937; color: #F9FAFB; padding: 10px 12px; border-radius: 8px;
  overflow: auto; margin: 8px 0;
}
.markdown-body :deep(pre code) { background: transparent; color: inherit; padding: 0; }
.markdown-body :deep(img) { max-width: 100%; border-radius: 6px; }
.markdown-body :deep(a) { color: var(--primary); }
.markdown-body :deep(table) { border-collapse: collapse; margin: 8px 0; }
.markdown-body :deep(th), .markdown-body :deep(td) { border: 1px solid #E5E7EB; padding: 4px 10px; font-size: 13px; }
.markdown-body :deep(blockquote) { border-left: 3px solid #E5E7EB; padding-left: 10px; color: #6B7280; margin: 8px 0; }
</style>
