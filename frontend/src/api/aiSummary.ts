import { api } from './http'
import type { AiSummary } from './types'

/** Claude 응답을 기다리므로 기본(15초)보다 길게 */
const CREATE_TIMEOUT_MS = 90_000

export const aiSummaryApi = {
  /** 지금 점수 기준일에 만들어 둔 요약. 없으면 null (Claude를 부르지 않는다) */
  find: (corpCode: string) =>
    api.get<AiSummary | null>(`/companies/${encodeURIComponent(corpCode)}/ai-summary`),
  /** 없으면 만들고 있으면 그대로 준다. 점수 계산 전 409, 키 없음 503, 호출 실패 502 */
  create: (corpCode: string) =>
    api.post<AiSummary>(`/companies/${encodeURIComponent(corpCode)}/ai-summary`, undefined, {
      timeout: CREATE_TIMEOUT_MS,
    }),
}
