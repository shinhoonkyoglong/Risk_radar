import type { Dashboard, RiskGrade, SystemStatus } from '@/api/types'
import { RISK_GRADES } from '@/api/types'

/** "2026-12-08" → "12/08" */
export function monthDay(date: string): string {
  return `${date.slice(5, 7)}/${date.slice(8, 10)}`
}

/** "2026Q3" → "2026년 3분기" (모르는 모양이면 그대로) */
export function quarterLabel(value: string): string {
  const match = /^(\d{4})Q([1-4])$/.exec(value)
  return match ? `${match[1]}년 ${match[2]}분기` : value
}

/** 상단 막대 문구: "점수 12/08 · 주가 12/05 · 재무 2026년 3분기 기준". 기준일이 없는 항목은 뺀다 */
export function baseDateLine(status: SystemStatus): string | null {
  const parts: string[] = []
  if (status.scoreBaseDate) {
    parts.push(`점수 ${monthDay(status.scoreBaseDate)}`)
  }
  if (status.dataBaseDate.price) {
    parts.push(`주가 ${monthDay(status.dataBaseDate.price)}`)
  }
  if (status.dataBaseDate.financial) {
    parts.push(`재무 ${quarterLabel(status.dataBaseDate.financial)}`)
  }
  return parts.length ? `${parts.join(' · ')} 기준` : null
}

export interface GradeSegment {
  grade: RiskGrade | null
  count: number
  /** 담당 기업 중 비율 (%) */
  percent: number
}

/** 등급 분포 막대. 위험한 등급부터, 0곳인 등급은 막대에서 뺀다 (범례에는 남김) */
export function gradeSegments(portfolio: Dashboard['portfolio']): GradeSegment[] {
  if (portfolio.total === 0) {
    return []
  }
  const segments: GradeSegment[] = [...RISK_GRADES]
    .reverse()
    .map((grade) => ({ grade, count: portfolio.grades[grade] ?? 0, percent: 0 }))
  segments.push({ grade: null, count: portfolio.unscored, percent: 0 })
  return segments
    .filter((s) => s.count > 0)
    .map((s) => ({ ...s, percent: (s.count / portfolio.total) * 100 }))
}
