<template>
  <div class="loading">
    <span class="spinner"></span>
    <div class="text">{{ text }}</div>
  </div>
</template>

<script setup>
defineProps({ text: { type: String, default: '加载中…' } })
</script>

<style scoped>
.loading { text-align: center; padding: 48px 0; color: var(--text-light); }
.spinner {
  display: inline-block; width: 26px; height: 26px;
  border: 3px solid var(--border); border-top-color: var(--primary);
  border-radius: 50%; animation: spin .8s linear infinite; margin-bottom: 10px;
}
.text { font-size: 14px; }
@keyframes spin { to { transform: rotate(360deg); } }
</style>
