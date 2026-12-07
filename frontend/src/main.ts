import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css'
import './assets/main.css'

import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router'
import { connectAuth } from './auth/connectAuth'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)
connectAuth(router)

app.mount('#app')
