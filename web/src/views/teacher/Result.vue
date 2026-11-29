<template>
  <AppLayout :menus="menus">
    <div class="page-title">项目结果</div>

    <template v-if="store.loaded">
    <div class="card" v-for="p in store.projects" :key="p.id">
      <div class="proj-head">
        <span class="proj-title">{{ p.title }}</span>
        <StatusTag :status="p.status" />
        <span class="text-muted">评分人数 {{ p.n }}</span>
        <span class="mono strong">F：{{ fmtF(p.F) }}</span>
        <span v-if="p.status === 'SCORING'" class="text-muted">（评分中，实时更新；关闭后冻结）</span>
        <span v-else-if="p.status === 'FINISHED'" class="text-muted">（已结束，数值冻结）</span>
      </div>
      <div class="dist-wrap" style="width: 320px;">
        <ScoreDistribution :scores="store.scoresOfProject(p.id)" />
      </div>
      <div class="table-wrap" v-if="scoresOf(p.id).length">
      <table class="table detail">
        <thead>
          <tr>
            <th>学生</th>
            <th class="num">加权总分</th>
            <th v-for="item in p.templateItems" :key="item.id">
              {{ item.dimensionName }}<span class="text-muted">({{ item.weight }}%)</span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in scoresOf(p.id)" :key="row.userId">
            <td>{{ row.userName }}</td>
            <td class="num mono">{{ row.totalScore == null ? '—' : row.totalScore.toFixed(1) }}</td>
            <td v-for="item in p.templateItems" :key="item.id" class="num mono">
              {{ dimOf(row, item.id) }}
            </td>
          </tr>
        </tbody>
      </table>
      </div>
      <div v-else class="text-muted">暂无评分</div>
    </div>
    </template>
    <ErrorState v-else-if="loadError" :text="loadError" @retry="reload" />
    <LoadingState v-else text="正在加载项目结果…" />

    <EmptyState v-if="store.loaded && !store.projects.length" text="暂无项目" />
    <div class="hint text-muted">
      注：评测分与各学生评分明细仅教师可见；学生之间评分互不可见。评分中项目 F 实时计算（教师可见），关闭评分后冻结公布。
    </div>
  </AppLayout>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import ScoreDistribution from '../../components/ScoreDistribution.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { useDataStore } from '../../store/data.js'

const menus = [
  { label: '项目管理', path: '/teacher/projects' },
  { label: '待审核', path: '/teacher/review' },
  { label: '项目结果', path: '/teacher/result' },
  { label: '学生得分', path: '/teacher/students' },
  { label: '教师账号', path: '/teacher/teachers' },
]

const store = useDataStore()

// 初始加载失败（如后端未启动）给出错误态 + 重试，避免 unhandled rejection 进 console
const loadError = ref('')
async function reload() {
  loadError.value = ''
  try {
    if (!store.loaded) await store.load()
    await Promise.all(store.projects.map((p) => store.ensureProjectScores(p.id)))
  } catch (e) {
    loadError.value = e.message || '加载失败，请确认后端服务已启动（:8180）'
  }
}
onMounted(reload)

const fmtF = (f) => (f == null ? '暂无评分' : f.toFixed(1))
const scoresOf = (id) => store.projectScores[id] || []
// 某学生行在某维度的分值（按维度名匹配）
const dimOf = (row, templateItemId) => {
  const item = row.items?.find((x) => x.dimensionName === dimNameOf(templateItemId))
  return item ? item.value : '—'
}
const dimNames = {}
function dimNameOf(templateItemId) {
  if (!dimNames[templateItemId]) {
    const p = store.projects.find((x) => x.templateItems?.some((i) => i.id === templateItemId))
    dimNames[templateItemId] = p?.templateItems?.find((i) => i.id === templateItemId)?.dimensionName || ''
  }
  return dimNames[templateItemId]
}
</script>

<style scoped>
.card { margin-bottom: 16px; }
.proj-head { display: flex; align-items: center; gap: 12px; margin-bottom: 10px; flex-wrap: wrap; }
.proj-title { font-size: 15px; font-weight: 600; }
.strong { font-size: 16px; font-weight: 700; color: var(--primary); }
.dist-wrap { margin-bottom: 12px; }
.detail { margin-top: 10px; font-size: 13px; }
.hint { margin-top: 12px; font-size: 13px; }
@media (max-width: 1024px) {
  .dist-wrap { width: 100% !important; max-width: 360px; }
  .proj-head { gap: 8px; font-size: 14px; }
}
</style>
