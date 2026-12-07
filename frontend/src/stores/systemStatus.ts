import { ref } from 'vue'
import { defineStore } from 'pinia'

import { dashboardApi } from '@/api/dashboard'
import type { SystemStatus } from '@/api/types'

/** 데이터 기준일·지연 (합의서 10장). 상단 막대(AppLayout)가 5분마다, 그리고 대시보드를 열 때 새로 읽는다 */
export const useSystemStatusStore = defineStore('systemStatus', () => {
  const status = ref<SystemStatus | null>(null)
  let latest = 0

  async function refresh() {
    const request = ++latest
    try {
      const next = await dashboardApi.systemStatus()
      if (request === latest) {
        status.value = next
      }
    } catch {
      // 다음 주기에 다시 읽는다. 기준일을 못 읽어도 화면은 그대로 쓸 수 있다
    }
  }

  function clear() {
    latest++
    status.value = null
  }

  return { status, refresh, clear }
})
