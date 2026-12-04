import { ref } from 'vue'
import { defineStore } from 'pinia'

import { notificationApi } from '@/api/notification'

/** 안 읽은 알림 수. 상단 메뉴(AppLayout)가 60초마다, 그리고 화면을 옮길 때 새로 읽는다 (합의서 8장) */
export const useNotificationStore = defineStore('notification', () => {
  const unread = ref(0)
  let latest = 0

  async function refresh() {
    const request = ++latest
    try {
      const { count } = await notificationApi.unreadCount()
      // 먼저 보낸 요청의 응답이 늦게 와서 최신 값을 덮지 않도록
      if (request === latest) {
        unread.value = count
      }
    } catch {
      // 다음 주기에 다시 읽는다
    }
  }

  async function read(id: number) {
    await notificationApi.read(id)
    await refresh()
  }

  function clear() {
    latest++
    unread.value = 0
  }

  return { unread, refresh, read, clear }
})
