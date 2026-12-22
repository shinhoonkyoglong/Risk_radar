import { api } from './http'
import type { WeeklyReport } from './types'

export const reportApi = {
  /** date(yyyy-MM-dd)가 속한 주(월~일). 없으면 지난주. 2020-01-01부터 이번 주까지 */
  weekly: (date?: string) =>
    api.get<WeeklyReport>('/reports/weekly', { params: { date: date || undefined } }),
}
