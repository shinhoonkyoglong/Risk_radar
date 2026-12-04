import { api } from './http'
import type { Notification, PageResponse } from './types'

export const notificationApi = {
  list: (page: number, size: number) =>
    api.get<PageResponse<Notification>>('/notifications', { params: { page, size } }),
  unreadCount: () => api.get<{ count: number }>('/notifications/unread-count'),
  read: (id: number) => api.patch<void>(`/notifications/${id}/read`),
}
