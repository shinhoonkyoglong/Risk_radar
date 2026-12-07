import { describe, expect, it } from 'vitest'

import type { SystemStatus } from '@/api/types'
import {
  baseDateLine,
  dayHeading,
  gradeSegments,
  groupEventsByDay,
  monthDay,
  quarterLabel,
} from '@/views/dashboard'

const status = (overrides: Partial<SystemStatus> = {}): SystemStatus => ({
  scoreBaseDate: '2026-12-08',
  dataBaseDate: { price: '2026-12-05', financial: '2026Q3' },
  lastSuccessAt: {},
  delayed: false,
  message: null,
  ...overrides,
})

describe('대시보드 표시', () => {
  it('기준일을 한 줄로 만든다', () => {
    expect(monthDay('2026-01-09')).toBe('01.09')
    expect(dayHeading('2026-12-07')).toBe('12월 7일 월요일')
    expect(quarterLabel('2026Q3')).toBe('2026년 3분기')
    expect(quarterLabel('이상한값')).toBe('이상한값')
    expect(baseDateLine(status())).toBe('점수 12월 8일, 주가 12월 5일, 재무 2026년 3분기 기준')
  })

  it('기준일이 없는 항목은 빼고, 하나도 없으면 null', () => {
    expect(baseDateLine(status({ dataBaseDate: { price: null, financial: '2026Q3' } }))).toBe(
      '점수 12월 8일, 재무 2026년 3분기 기준',
    )
    expect(
      baseDateLine(status({ scoreBaseDate: null, dataBaseDate: { price: null, financial: null } })),
    ).toBeNull()
  })

  it('등급 분포는 위험한 등급부터, 0곳은 빼고 비율을 붙인다', () => {
    const segments = gradeSegments({
      total: 4,
      grades: { NORMAL: 1, WATCH: 0, CAUTION: 0, DANGER: 2 },
      unscored: 1,
    })
    expect(segments).toEqual([
      { grade: 'DANGER', count: 2, percent: 50 },
      { grade: 'NORMAL', count: 1, percent: 25 },
      { grade: null, count: 1, percent: 25 },
    ])
    expect(
      gradeSegments({
        total: 0,
        grades: { NORMAL: 0, WATCH: 0, CAUTION: 0, DANGER: 0 },
        unscored: 0,
      }),
    ).toEqual([])
  })

  it('위험 이벤트는 공시일로 묶고, 같은 날은 심각한 것과 담당 기업 먼저', () => {
    const event = (
      rceptNo: string,
      disclosedDate: string,
      severity: 'CRITICAL' | 'HIGH',
      mine: boolean,
    ) => ({
      rceptNo,
      corpCode: '00000000',
      corpName: rceptNo,
      eventType: 'REHABILITATION' as const,
      severity,
      eventDate: disclosedDate,
      disclosedDate,
      title: null,
      mine,
    })
    const days = groupEventsByDay([
      event('a', '2026-12-04', 'HIGH', true),
      event('b', '2026-12-07', 'HIGH', false),
      event('c', '2026-12-04', 'CRITICAL', false),
      event('d', '2026-12-04', 'HIGH', false),
      event('e', '2026-12-07', 'HIGH', true),
    ])
    expect(days.map((d) => [d.date, d.events.map((e) => e.rceptNo).join('')])).toEqual([
      ['2026-12-07', 'eb'],
      ['2026-12-04', 'cad'],
    ])
  })
})
