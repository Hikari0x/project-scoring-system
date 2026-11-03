<template>
  <AppLayout :menus="menus">
    <div class="page-title">全员得分</div>

    <div class="card">
      <table class="table">
        <thead>
          <tr>
            <th>排名</th>
            <th>用户</th>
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
      <EmptyState v-if="!ranked.length" text="暂无评分数据" />
    </div>
  </AppLayout>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import EmptyState from '../../components/EmptyState.vue'
import { useDataStore } from '../../store/data.js'

const menus = [
  { label: '项目管理', path: '/admin/projects' },
  { label: '项目结果', path: '/admin/result' },
  { label: '全员得分', path: '/admin/users' },
  { label: '管理员账号', path: '/admin/admins' },
]

const store = useDataStore()
onMounted(async () => {
  if (!store.loaded) await store.load()
})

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
