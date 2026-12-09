<template>
  <AppLayout :menus="menus">
    <div class="page-title">我的得分</div>

    <div class="cards">
      <div class="card stat">
        <div class="stat-label">累计准确度</div>
        <div class="stat-value mono">{{ fmtAcc(summary.accuracy) }}</div>
      </div>
      <div class="card stat">
        <div class="stat-label">参与项目数</div>
        <div class="stat-value mono">{{ summary.count }}</div>
      </div>
    </div>

    <div class="card">
      <template v-if="store.loaded">
        <div class="table-wrap">
          <table class="table">
        <thead>
          <tr>
            <th>项目名</th>
            <th>状态</th>
            <th>我的加权总分</th>
            <th>维度明细</th>
            <th class="num">项目最终成绩 F</th>
            <th class="num">我的准确度 u</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.projectId">
            <td>{{ row.title }}</td>
            <td><StatusTag :status="row.status" /></td>
            <td class="num mono">{{ row.myTotal == null ? '—' : row.myTotal.toFixed(1) }}</td>
            <td class="dims">
              <span v-for="it in row.items" :key="it.dimensionName" class="dim-chip">
                {{ it.dimensionName }} {{ it.value }}
              </span>
              <span v-if="!row.items?.length" class="text-muted">—</span>
            </td>
            <td class="num mono">{{ fmtF(row.F) }}</td>
            <td class="num mono">
              {{ row.u == null ? '—' : row.u.toFixed(1) }}
              <span v-if="row.myTotal == null" class="text-muted note">（未评分，记 0 分）</span>
              <span v-else-if="row.u != null" class="text-muted note">（相差 {{ gap(row) }} 分）</span>
            </td>
          </tr>
        </tbody>
        </table>
        </div>
        <EmptyState v-if="!rows.length" text="还没有参与过项目评分" />
      </template>
      <ErrorState v-else-if="loadError" :text="loadError" @retry="reload" />
      <LoadingState v-else text="正在加载我的得分…" />
    </div>

    <div class="hint text-muted">
      注：评分中项目显示实时 F 与 u（仅本人可见，随他人打分变化）；已结束项目数值冻结。累计准确度统计你作为评委的所有项目，其中到期未评分的项目按 0 分计入（v1.27）。
    </div>
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { useDataStore } from '../../store/data.js'

const menus = [
  { label: '项目测试与评分', path: '/student/score' },
  { label: '我的项目', path: '/student/projects' },
  { label: '我的得分', path: '/student/mine' },
]

const store = useDataStore()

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
onMounted(reload)

// 必须用 computed 包一层：直接 `const rows = store.myScoreRows` 会在 setup 时把当时的空数组
// 拷贝下来，后续 store.load() 填充数据也不会触发更新（进页面即空白）。
const rows = computed(() => store.myScoreRows)
const summary = computed(() => store.mySummary)

const fmtAcc = (v) => (v == null ? '暂无数据' : v.toFixed(1))
const fmtF = (f) => (f == null ? '—' : f.toFixed(1))
const gap = (row) => (row.F == null ? '—' : Math.abs(row.myTotal - row.F).toFixed(1))
</script>

<style scoped>
.cards { display: flex; gap: 14px; margin-bottom: 14px; }
.stat { flex: 1; text-align: center; }
.stat-label { color: var(--text-light); font-size: 13px; }
.stat-value { font-size: 28px; font-weight: 700; color: var(--primary); margin-top: 4px; }
.note { font-size: 12px; }
.dims { display: flex; gap: 6px; flex-wrap: wrap; max-width: 360px; }
.dim-chip {
  display: inline-block; padding: 1px 8px; border-radius: 999px; background: #F3F4F6;
  font-size: 12px; color: #4B5563; white-space: nowrap;
}
.hint { margin-top: 12px; font-size: 13px; }
@media (max-width: 1024px) {
  .cards { flex-direction: column; }
  .stat { padding: 10px; }
}
</style>
