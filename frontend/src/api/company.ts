import { api } from './http'
import type {
  CompanyDetail,
  CompanyListQuery,
  CompanySummary,
  CompanyTrend,
  PageResponse,
} from './types'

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
  /** 기업 상세 (F209). 대상 기업이 아니면 404 COMPANY_NOT_FOUND */
  detail: (corpCode: string) =>
    api.get<CompanyDetail>(`/companies/${encodeURIComponent(corpCode)}`),
  /** 점수·주가 추이. months는 1~84 */
  trend: (corpCode: string, months: number) =>
    api.get<CompanyTrend>(`/companies/${encodeURIComponent(corpCode)}/trend`, {
      params: { months },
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
