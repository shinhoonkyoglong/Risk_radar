import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { notificationApi } from '@/api/notification'
import { useNotificationStore } from '@/stores/notification'

describe('안 읽은 알림 수', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.restoreAllMocks()
  })

  it('늦게 온 이전 응답은 버린다', async () => {
    let resolveFirst!: (value: { count: number }) => void
    vi.spyOn(notificationApi, 'unreadCount')
      .mockReturnValueOnce(new Promise((resolve) => (resolveFirst = resolve)))
      .mockResolvedValueOnce({ count: 1 })
    const store = useNotificationStore()

    const first = store.refresh()
    await store.refresh()
    resolveFirst({ count: 2 })
    await first

    expect(store.unread).toBe(1)
  })

  it('조회에 실패하면 이전 값을 둔다', async () => {
    vi.spyOn(notificationApi, 'unreadCount')
      .mockResolvedValueOnce({ count: 3 })
      .mockRejectedValueOnce(new Error('network'))
    const store = useNotificationStore()

    await store.refresh()
    await store.refresh()

    expect(store.unread).toBe(3)
  })
})
