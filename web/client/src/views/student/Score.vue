<template>
  <AppLayout :menus="menus">
    <div class="page-title">项目测试与评分</div>

    <!-- 测试列表：已发布项目均可运行沙箱测试 -->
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
      <div class="row">
        <span class="label">沙箱：</span>
        <StatusTag :status="p.runStatus" />
        <button
          v-if="p.runStatus !== 'RUNNING' && p.runStatus !== 'STARTING'"
          class="btn btn-primary"
          :disabled="p.runStatus === 'STARTING'"
          @click="onRun(p)"
        >运行测试</button>
        <template v-if="p.runStatus === 'RUNNING'">
          <a class="btn btn-primary" :href="runUrl(p.id)" target="_blank" rel="noopener">打开沙箱</a>
          <button class="btn btn-ghost" @click="onStop(p)">回收环境</button>
        </template>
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
              min="0"
              max="100"
              placeholder="0~100"
              @input="clampInput(scoring[p.id].values, item.id)"
            />
          </div>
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

    <EmptyState v-if="!publishedProjects.length" text="暂无已发布的测试项目" />
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import { useDataStore } from '../../store/data.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目测试与评分', path: '/student/score' },
  { label: '我的得分', path: '/student/mine' },
]

const store = useDataStore()

// projectId -> { values: {itemId: number}, loading, submitting }
const scoring = reactive({})
const scoringState = (pid) => {
  if (!scoring[pid]) scoring[pid] = { values: {}, loading: false, submitting: false }
  return scoring[pid]
}

onMounted(async () => {
  if (!store.loaded) await store.load()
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
  try {
    const updated = await store.runProject(p.id)
    toast(updated.runStatus === 'RUNNING' ? '沙箱已启动，可点击“打开沙箱”' : '沙箱启动中，请稍后刷新')
  } catch (e) {
    toast(e.message || '启动失败', 'error')
  }
}
async function onStop(p) {
  try {
    await store.stopProject(p.id)
    toast('沙箱已回收')
  } catch (e) {
    toast(e.message || '回收失败', 'error')
  }
}

async function onSubmit(p) {
  const st = scoringState(p.id)
  const items = p.templateItems.map((item) => ({
    projectTemplateItemId: item.id,
    value: st.values[item.id],
  }))
  // v-model.number 输入非法内容会得到 ''（空字符串绕过 == null 判断），必须 typeof 收紧
  if (items.some((it) => typeof it.value !== 'number' || it.value < 0 || it.value > 100)) {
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
.score-box { margin-top: 12px; padding: 12px 14px; background: #F9FAFB; border-radius: 8px; }
.score-title { font-size: 14px; font-weight: 600; margin-bottom: 10px; }
.dim-row { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.dim-name { flex: 1; font-size: 14px; }
.dim-input { width: 120px; }
.score-actions { display: flex; align-items: center; gap: 12px; margin-top: 10px; }
</style>
