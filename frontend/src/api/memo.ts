import { api } from './http'
import type { CompanyMemo, PageResponse } from './types'

/** 메모 최대 글자 수 (서버 MemoService.MAX_LENGTH와 같게) */
export const MEMO_MAX_LENGTH = 1000

export const memoApi = {
  /** 이 기업의 내 메모. 최근 작성부터 */
  list: (corpCode: string, page: number, size: number) =>
    api.get<PageResponse<CompanyMemo>>(`/companies/${encodeURIComponent(corpCode)}/memos`, {
      params: { page, size },
    }),
  create: (corpCode: string, content: string) =>
    api.post<CompanyMemo>(`/companies/${encodeURIComponent(corpCode)}/memos`, { content }),
  update: (id: number, content: string) => api.put<CompanyMemo>(`/memos/${id}`, { content }),
  remove: (id: number) => api.delete<void>(`/memos/${id}`),
}
