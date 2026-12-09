import type { Dashboard, DashboardRiskEvent, RiskGrade, SystemStatus } from '@/api/types'
import { RISK_GRADES, SEVERITIES } from '@/api/types'

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토']

/** "2026-12-08" → "12.08" (표 안의 짧은 날짜) */
export function monthDay(date: string): string {
  return `${date.slice(5, 7)}.${date.slice(8, 10)}`
}

/** "2026-12-08" → "12월 8일" */
export function shortDate(date: string): string {
  return `${Number(date.slice(5, 7))}월 ${Number(date.slice(8, 10))}일`
}

/** "2026-12-07" → "12월 7일 월요일" (목록을 날짜로 묶을 때 머리) */
export function dayHeading(date: string): string {
  const [y, m, d] = date.split('-').map(Number)
  const weekday = WEEKDAYS[new Date(y!, m! - 1, d!).getDay()]
  return `${shortDate(date)} ${weekday}요일`
}

/** "2026Q3" → "2026년 3분기" (모르는 모양이면 그대로) */
export function quarterLabel(value: string): string {
  const match = /^(\d{4})Q([1-4])$/.exec(value)
  return match ? `${match[1]}년 ${match[2]}분기` : value
}

/** 상단 기준일 문구: "점수 12월 8일, 주가 12월 5일, 재무 2026년 3분기 기준". 기준일이 없는 항목은 뺀다 */
export function baseDateLine(status: SystemStatus): string | null {
  const parts: string[] = []
  if (status.scoreBaseDate) {
    parts.push(`점수 ${shortDate(status.scoreBaseDate)}`)
  }
  if (status.dataBaseDate.price) {
    parts.push(`주가 ${shortDate(status.dataBaseDate.price)}`)
  }
  if (status.dataBaseDate.financial) {
    parts.push(`재무 ${quarterLabel(status.dataBaseDate.financial)}`)
  }
  return parts.length ? `${parts.join(', ')} 기준` : null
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

export interface EventDay {
  date: string
  events: DashboardRiskEvent[]
}

/** 위험 이벤트를 공시일로 묶는다. 최근 날짜부터, 같은 날은 심각한 것 → 담당 기업 순 */
export function groupEventsByDay(events: DashboardRiskEvent[]): EventDay[] {
  const days = new Map<string, DashboardRiskEvent[]>()
  for (const event of events) {
    const list = days.get(event.disclosedDate) ?? []
    list.push(event)
    days.set(event.disclosedDate, list)
  }
  const rank = (e: DashboardRiskEvent) => SEVERITIES.indexOf(e.severity) * 2 + (e.mine ? 0 : 1)
  return [...days.entries()]
    .sort(([a], [b]) => b.localeCompare(a))
    .map(([date, list]) => ({ date, events: [...list].sort((a, b) => rank(a) - rank(b)) }))
}
