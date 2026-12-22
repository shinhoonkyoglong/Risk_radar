import type { RiskGrade, ScoreAt, WeeklyReport } from '@/api/types'
import { RISK_GRADE_LABELS } from '@/constants/labels'

/**
 * 날짜 문자열(yyyy-MM-dd)끼리 계산한다. 시간대 때문에 하루가 밀리지 않도록 UTC 자정으로만 다룬다.
 */
function parse(date: string): Date {
  return new Date(`${date}T00:00:00Z`)
}

function format(date: Date): string {
  return date.toISOString().slice(0, 10)
}

export function addDays(date: string, days: number): string {
  const d = parse(date)
  d.setUTCDate(d.getUTCDate() + days)
  return format(d)
}

/** 그 날짜가 속한 주의 월요일 */
export function mondayOf(date: string): string {
  const day = parse(date).getUTCDay() // 0 = 일요일
  return addDays(date, day === 0 ? -6 : 1 - day)
}

/** 다음 주로 갈 수 있는지 (이번 주까지만) */
export function hasNextWeek(weekStart: string, today: string): boolean {
  return addDays(weekStart, 7) <= mondayOf(today)
}

/** "2026-11-02", "2026-11-08" → "2026년 11월 2일 ~ 11월 8일" (해가 바뀌면 끝에도 연도) */
export function weekLabel(start: string, end: string): string {
  const [sy, sm, sd] = start.split('-').map(Number)
  const [ey, em, ed] = end.split('-').map(Number)
  return `${sy}년 ${sm}월 ${sd}일 ~ ${ey !== sy ? `${ey}년 ` : ''}${em}월 ${ed}일`
}

/** "2026-11-05" → "11. 5." 처럼 짧게 */
export function shortDate(date: string | null): string {
  if (!date) {
    return '-'
  }
  const [, m, d] = date.split('-').map(Number)
  return `${m}/${d}`
}

/** 점수 변화: +30 / -5 / 0 */
export function signed(value: number): string {
  return value > 0 ? `+${value}` : String(value)
}

/** 등락률(%): 값이 없으면 "-" */
export function percent(value: number | null): string {
  if (value == null) {
    return '-'
  }
  const text = value.toLocaleString('ko-KR', { maximumFractionDigits: 1 })
  return value > 0 ? `+${text}%` : `${text}%`
}

export function gradeText(score: ScoreAt | null): string {
  return score ? `${RISK_GRADE_LABELS[score.grade]} ${score.score}점` : '점수 없음'
}

/** 등급이 나빠졌으면 1, 좋아졌으면 -1, 그대로면 0 */
export function gradeDirection(before: ScoreAt | null, after: ScoreAt | null): number {
  if (!before || !after) {
    return 0
  }
  const order: RiskGrade[] = ['NORMAL', 'WATCH', 'CAUTION', 'DANGER']
  return Math.sign(order.indexOf(after.grade) - order.indexOf(before.grade))
}

function csvCell(value: string | number | null): string {
  const text = value == null ? '' : String(value)
  return /[",\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

/**
 * 기업별 한 줄 CSV. 엑셀에서 한글이 깨지지 않게 BOM을 붙인다.
 * 종목코드는 엑셀이 앞의 0을 지우지 않도록 ="005930" 꼴로 쓴다.
 */
export function toCsv(report: WeeklyReport): string {
  const header = [
    '기업명',
    '종목코드',
    '주 시작 등급',
    '주 시작 점수',
    '주 끝 등급',
    '주 끝 점수',
    '점수 변화',
    '종가',
    '주간 등락률(%)',
    '3개월 등락률(%)',
    '이번 주 위험 이벤트',
    '이번 주 메모',
  ]
  const prices = new Map(report.prices.map((p) => [p.corpCode, p]))
  const rows = report.companies.map((c) => {
    const price = prices.get(c.corpCode)
    return [
      c.corpName,
      `="${c.stockCode}"`,
      c.before ? RISK_GRADE_LABELS[c.before.grade] : null,
      c.before?.score ?? null,
      c.after ? RISK_GRADE_LABELS[c.after.grade] : null,
      c.after?.score ?? null,
      c.before && c.after ? c.after.score - c.before.score : null,
      price?.closePrice ?? null,
      price?.weekChange ?? null,
      price?.threeMonthChange ?? null,
      report.events.filter((e) => e.corpCode === c.corpCode).length,
      report.memos.filter((m) => m.corpCode === c.corpCode).length,
    ]
  })
  return '﻿' + [header, ...rows].map((row) => row.map(csvCell).join(',')).join('\r\n')
}
