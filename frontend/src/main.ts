import { createApp } from 'vue'
import App from './App.vue'
import { installAccountSession } from './api/accountSession'
import { applyStoredProfitColours } from './profitColours'
import './styles.css'

applyStoredProfitColours()
installAccountSession()
createApp(App).mount('#app')
