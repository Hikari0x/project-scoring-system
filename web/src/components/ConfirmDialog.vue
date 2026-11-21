<template>
  <div class="confirm-mask" @click.self="$emit('cancel')">
    <div class="confirm-card">
      <div class="title">{{ title }}</div>
      <div class="content" v-if="content">{{ content }}</div>
      <div class="actions">
        <button class="btn btn-ghost" :disabled="busy" @click="$emit('cancel')">取消</button>
        <button
          class="btn"
          :class="danger ? 'btn-danger' : 'btn-primary'"
          :disabled="busy"
          @click="$emit('confirm')"
        >
          {{ busy ? '处理中…' : okText }}
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  content: { type: String, default: '' },
  danger: { type: Boolean, default: false },
  okText: { type: String, default: '确认' },
  busy: { type: Boolean, default: false }, // 异步确认进行中：防重复点击
})
defineEmits(['confirm', 'cancel'])
</script>

<style scoped>
.confirm-mask {
  position: fixed; inset: 0; background: rgba(0,0,0,.35);
  display: flex; align-items: center; justify-content: center; z-index: 999;
}
.confirm-card { width: 360px; background: #fff; border-radius: 12px; padding: 20px; }
.title { font-size: 16px; font-weight: 600; }
.content { margin: 12px 0; color: var(--text-light); font-size: 14px; }
.actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 16px; }
</style>
