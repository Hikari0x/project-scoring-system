<template>
  <div class="dist">
    <div class="dist-bar" v-for="(count, label) in bins" :key="label">
      <span class="dist-label">{{ label }}</span>
      <div class="dist-track">
        <div class="dist-fill" :style="{ width: barWidth(count) }"></div>
      </div>
      <span class="dist-count mono">{{ count }}人</span>
    </div>
    <div class="text-muted" v-if="binsEmpty">暂无评分</div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  scores: { type: Array, required: true }, // 该项目所有评分
})

const BINS = [
  { label: '90~100', test: (s) => s >= 90 },
  { label: '80~89', test: (s) => s >= 80 && s < 90 },
  { label: '70~79', test: (s) => s >= 70 && s < 80 },
  { label: '60~69', test: (s) => s >= 60 && s < 70 },
  { label: '0~59', test: (s) => s < 60 },
]
const maxCount = computed(() => props.scores.length || 1)
const bins = computed(() => {
  const out = {}
  BINS.forEach((b) => {
    out[b.label] = props.scores.filter(b.test).length
  })
  return out
})
const binsEmpty = computed(() => props.scores.length === 0)
const barWidth = (count) => `${(count / maxCount.value) * 100}%`
</script>

<style scoped>
.dist { display: flex; flex-direction: column; gap: 8px; }
.dist-bar { display: flex; align-items: center; gap: 10px; font-size: 13px; }
.dist-label { width: 64px; color: var(--text-light); }
.dist-track { flex: 1; height: 16px; background: #F3F4F6; border-radius: 4px; overflow: hidden; }
.dist-fill { height: 100%; background: var(--primary); transition: width .3s; }
.dist-count { width: 44px; text-align: right; }
</style>
