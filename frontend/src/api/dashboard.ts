import { api } from './http'
import type { Dashboard, SystemStatus } from './types'

export const dashboardApi = {
  get: () => api.get<Dashboard>('/dashboard'),
  /** 데이터 기준일·지연 (합의서 10장) */
  systemStatus: () => api.get<SystemStatus>('/system/status'),
}
