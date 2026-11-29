<template>
  <span class="tag" :class="cls">{{ label }}</span>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  status: { type: String, required: true }, // 项目状态或运行状态
})

const map = {
  // 项目状态机
  IMPORTED: { label: '已导入', cls: 'imported' },
  IN_REVIEW: { label: '评测中', cls: 'review' },
  AWAITING_REVIEW: { label: '待审核', cls: 'awaiting' },
  REJECTED: { label: '已驳回', cls: 'rejected' },
  PENDING: { label: '待评分', cls: 'pending' },
  SCORING: { label: '评分中', cls: 'scoring' },
  FINISHED: { label: '已结束', cls: 'finished' },
  // 运行状态机（与评分状态正交）
  NOT_STARTED: { label: '未运行', cls: 'idle' },
  STARTING: { label: '启动中', cls: 'starting' },
  RUNNING: { label: '运行中', cls: 'running' },
  STOPPED: { label: '已回收', cls: 'idle' },
  FAILED: { label: '启动失败', cls: 'failed' },
}
const label = computed(() => map[props.status]?.label || props.status)
const cls = computed(() => map[props.status]?.cls || 'pending')
</script>

<style scoped>
.tag {
  display: inline-block; padding: 2px 10px; border-radius: 999px; font-size: 12px; line-height: 1.6;
  white-space: nowrap;
}
.imported { background: #E5E7EB; color: #4B5563; }
.review { background: #EDE9FE; color: #6D28D9; }
.awaiting { background: #DBEAFE; color: #1D4ED8; }
.rejected { background: #FEE2E2; color: #B91C1C; }
.pending { background: #FEF3C7; color: #B45309; }
.scoring { background: #DCFCE7; color: #166534; }
.finished { background: #E5E7EB; color: #4B5563; }
.idle { background: #F3F4F6; color: #6B7280; }
.starting { background: #DBEAFE; color: #1D4ED8; }
.running { background: #D1FAE5; color: #047857; }
.failed { background: #FEE2E2; color: #B91C1C; }
</style>
