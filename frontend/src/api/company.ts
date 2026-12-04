import { api } from './http'
import type { CompanyListQuery, CompanySummary, PageResponse } from './types'

export const companyApi = {
  /** 기업 목록 (F101·F102). 여러 값은 industryGroup=A&industryGroup=B 형식으로 보낸다 (Spring 바인딩) */
  list: (query: CompanyListQuery) =>
    api.get<PageResponse<CompanySummary>>('/companies', {
      params: {
        ...query,
        keyword: query.keyword.trim() || undefined,
        mine: query.mine || undefined,
      },
      paramsSerializer: { indexes: null },
    }),
}

export const portfolioApi = {
  list: () => api.get<CompanySummary[]>('/members/me/portfolio'),
  /** 대상 기업만, 최대 50곳 (넘으면 409 PORTFOLIO_LIMIT_EXCEEDED). 이미 있으면 그대로 성공 */
  add: (corpCode: string) =>
    api.post<void>(`/members/me/portfolio/${encodeURIComponent(corpCode)}`),
  remove: (corpCode: string) =>
    api.delete<void>(`/members/me/portfolio/${encodeURIComponent(corpCode)}`),
}
