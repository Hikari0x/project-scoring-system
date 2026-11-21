<template>
  <div class="empty">
    <div class="icon">📭</div>
    <div class="text">{{ text }}</div>
  </div>
</template>

<script setup>
defineProps({ text: { type: String, default: '暂无数据' } })
</script>

<style scoped>
.empty { text-align: center; padding: 48px 0; color: var(--text-light); }
.icon { font-size: 36px; margin-bottom: 8px; }
</style>
