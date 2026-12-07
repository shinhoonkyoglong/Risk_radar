import { describe, expect, it } from 'vitest'

import type { SystemStatus } from '@/api/types'
import { baseDateLine, gradeSegments, monthDay, quarterLabel } from '@/views/dashboard'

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
    expect(monthDay('2026-01-09')).toBe('01/09')
    expect(quarterLabel('2026Q3')).toBe('2026년 3분기')
    expect(quarterLabel('이상한값')).toBe('이상한값')
    expect(baseDateLine(status())).toBe('점수 12/08 · 주가 12/05 · 재무 2026년 3분기 기준')
  })

  it('기준일이 없는 항목은 빼고, 하나도 없으면 null', () => {
    expect(baseDateLine(status({ dataBaseDate: { price: null, financial: '2026Q3' } }))).toBe(
      '점수 12/08 · 재무 2026년 3분기 기준',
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
})
