import { api } from './http'
import type { EventType, PageResponse, Severity } from './types'

// 관리자 분류 규칙·검수·재분류 (F214). 백엔드 classifier/ClassificationRuleService, EventReviewService 를 옮긴 타입

/** classifier/FilerCondition */
export const FILER_CONDITIONS = ['ANY', 'EXCHANGE', 'COMPANY'] as const
export type FilerCondition = (typeof FILER_CONDITIONS)[number]

export const FILER_CONDITION_LABELS: Record<FilerCondition, string> = {
  ANY: '회사·거래소 모두',
  EXCHANGE: '거래소 공시만',
  COMPANY: '회사 공시만',
}

export interface RuleRequest {
  name: string
  /** 모두 포함해야 일치 (AND). 저장할 때 공백·가운뎃점이 지워진다 */
  includeKeywords: string[]
  /** 하나라도 포함되면 불일치 (OR) */
  excludeKeywords: string[]
  filerCondition: FilerCondition
  eventType: EventType
  severity: Severity
  /** 0~1000, 클수록 우선 */
  priority: number
  enabled: boolean
}

export interface Rule extends RuleRequest {
  id: number
  updatedAt: string
  /** 마지막으로 고친 관리자 닉네임 (초기 규칙이면 null) */
  updatedBy: string | null
}

export interface RulePreview {
  since: string
  scanned: number
  matched: number
  samples: {
    rceptNo: string
    corpCode: string
    corpName: string | null
    title: string
    exchange: boolean
    rceptDate: string
    currentEventType: EventType | null
    currentStatus: string | null
  }[]
}

export type ReviewKind = 'CORRECTION' | 'WITHDRAWAL'
export type ReviewDecision = 'ACTIVATE' | 'DISMISS'

export interface ReviewItem {
  rceptNo: string
  corpCode: string
  corpName: string | null
  eventType: EventType
  severity: Severity
  disclosedDate: string
  title: string | null
  kind: ReviewKind
}

export interface ClassificationSummary {
  total: number
  classified: number
  needsReview: number
  skipped: number
}

export const adminApi = {
  rules: () => api.get<Rule[]>('/admin/rules'),
  createRule: (rule: RuleRequest) => api.post<Rule>('/admin/rules', rule),
  updateRule: (id: number, rule: RuleRequest) => api.put<Rule>(`/admin/rules/${id}`, rule),
  previewRule: (rule: RuleRequest) => api.post<RulePreview>('/admin/rules/preview', rule),
  needsReview: (page: number, size: number) =>
    api.get<PageResponse<ReviewItem>>('/admin/disclosures/needs-review', {
      params: { page, size },
    }),
  review: (rceptNo: string, decision: ReviewDecision) =>
    api.post<void>(`/admin/disclosures/${encodeURIComponent(rceptNo)}/review`, { decision }),
  /** 1년치에 10초 안팎이라 기본 제한 시간(15초)보다 길게 기다린다 */
  reclassify: (from: string, to: string) =>
    api.post<ClassificationSummary>('/admin/reclassify', { from, to }, { timeout: 180_000 }),
}

/** 키워드 입력칸(쉼표·줄바꿈 구분) → 배열. 빈 값과 중복은 뺀다 */
export function parseKeywords(text: string): string[] {
  return [
    ...new Set(
      text
        .split(/[,\n]/)
        .map((k) => k.trim())
        .filter((k) => k.length > 0),
    ),
  ]
}
