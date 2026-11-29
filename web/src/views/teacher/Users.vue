<template>
  <AppLayout :menus="menus">
    <div class="page-title">学生得分</div>

    <div class="card">
      <template v-if="store.loaded">
        <div class="table-wrap">
          <table class="table">
        <thead>
          <tr>
            <th>排名</th>
            <th>学生</th>
            <th class="num">参与项目数</th>
            <th class="num">累计准确度 u</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, i) in ranked" :key="row.id" :class="{ top: i === 0 }">
            <td>
              <span v-if="i === 0" class="crown">👑</span>{{ i + 1 }}
            </td>
            <td>{{ row.name }}</td>
            <td class="num">{{ row.count }}</td>
            <td class="num mono">{{ fmtAcc(row.accuracy) }}</td>
          </tr>
        </tbody>
        </table>
        </div>
        <EmptyState v-if="!ranked.length" text="暂无评分数据" />
      </template>
      <ErrorState v-else-if="loadError" :text="loadError" @retry="reload" />
      <LoadingState v-else text="正在加载学生得分…" />
    </div>

    <div class="hint text-muted">
      注：累计准确度 = 该学生参与过的项目 u 的平均值（保留 1 位小数）。评分中项目的 F 实时计算，故 u 也会随之变化；关闭评分后数值冻结。仅教师可见。
    </div>
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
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
  } catch (e) {
    loadError.value = e.message || '加载失败，请确认后端服务已启动（:8180）'
  }
}
onMounted(reload)

const ranked = computed(() => {
  const list = store.ranking.filter((r) => r.accuracy != null)
  list.sort((a, b) => b.accuracy - a.accuracy)
  return list
})
const fmtAcc = (v) => (v == null ? '暂无数据' : v.toFixed(1))
</script>

<style scoped>
.crown { margin-right: 4px; }
tr.top td { background: #EFF6FF; font-weight: 600; }
</style>
