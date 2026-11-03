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
              <span v-if="row.u != null" class="text-muted note">（相差 {{ gap(row) }} 分）</span>
            </td>
          </tr>
        </tbody>
      </table>
      <EmptyState v-if="!rows.length" text="还没有参与过项目评分" />
    </div>

    <div class="hint text-muted">注：F 仅「已结束」项目公布；「评分中」保密，u 待结束后计算。</div>
  </AppLayout>
</template>

<script setup>
import { onMounted } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import { useDataStore } from '../../store/data.js'

const menus = [
  { label: '项目测试与评分', path: '/user/score' },
  { label: '我的得分', path: '/user/mine' },
]

const store = useDataStore()

onMounted(async () => {
  if (!store.loaded) await store.load()
})

const rows = store.myScoreRows
const summary = store.mySummary

const fmtAcc = (v) => (v == null ? '暂无数据' : v.toFixed(1))
const fmtF = (f) => (f == null ? '保密' : f.toFixed(1))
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
</style>
