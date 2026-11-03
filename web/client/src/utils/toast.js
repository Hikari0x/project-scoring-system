import { reactive } from 'vue'

// 极简 toast：全局挂载一个容器，push 后自动消失
export const toasts = reactive([])
let seq = 0

export function toast(message, type = 'success', duration = 2200) {
  const id = ++seq
  toasts.push({ id, message, type })
  setTimeout(() => {
    const i = toasts.findIndex((t) => t.id === id)
    if (i >= 0) toasts.splice(i, 1)
  }, duration)
}
