<template>
  <div class="error-state">
    <div class="icon">⚠️</div>
    <div class="text">{{ text }}</div>
    <button class="btn btn-ghost retry" @click="$emit('retry')">重试</button>
  </div>
</template>

<script setup>
defineProps({
  text: { type: String, default: '加载失败，请检查后端服务是否启动' },
})
defineEmits(['retry'])
</script>

<style scoped>
.error-state { text-align: center; padding: 48px 0; color: var(--text-light); }
.icon { font-size: 36px; margin-bottom: 8px; }
.text { font-size: 14px; margin-bottom: 14px; }
.retry { margin: 0 auto; }
</style>
