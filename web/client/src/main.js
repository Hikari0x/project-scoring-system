import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router/index.js'
import { setUnauthorizedHandler } from './api/index.js'
import { useUserStore } from './store/user.js'
import './styles/theme.css'

// 业务接口 401（登录过期/令牌无效）：清登录态与数据缓存，回登录页。
// 在 main.js 注入回调，避免 api 层直接 import router/store 造成循环依赖。
setUnauthorizedHandler(() => {
  const user = useUserStore()
  user.logout()
  router.push('/login')
})

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
