import { describe, expect, it } from 'vitest'

import type { WeeklyReport } from '@/api/types'
import {
  addDays,
  gradeDirection,
  hasNextWeek,
  mondayOf,
  percent,
  toCsv,
  weekLabel,
} from '@/views/weeklyReport'

describe('주간 리포트 도우미', () => {
  it('주의 월요일과 이동을 날짜 문자열로 계산한다', () => {
    expect(mondayOf('2026-11-08')).toBe('2026-11-02') // 일요일
    expect(mondayOf('2026-11-02')).toBe('2026-11-02')
    expect(mondayOf('2026-11-04')).toBe('2026-11-02')
    expect(addDays('2026-12-28', 7)).toBe('2027-01-04')
    expect(hasNextWeek('2026-11-30', '2026-12-09')).toBe(true)
    expect(hasNextWeek('2026-12-07', '2026-12-09')).toBe(false)
  })

  it('주 표시와 등락률, 등급 방향', () => {
    expect(weekLabel('2026-11-02', '2026-11-08')).toBe('2026년 11월 2일 ~ 11월 8일')
    expect(weekLabel('2026-12-28', '2027-01-03')).toBe('2026년 12월 28일 ~ 2027년 1월 3일')
    expect(percent(null)).toBe('-')
    expect(percent(12.34)).toBe('+12.3%')
    expect(percent(-20)).toBe('-20%')
    const at = (grade: 'WATCH' | 'DANGER') => ({ baseDate: '2026-11-08', score: 0, grade })
    expect(gradeDirection(at('WATCH'), at('DANGER'))).toBe(1)
    expect(gradeDirection(at('DANGER'), at('WATCH'))).toBe(-1)
    expect(gradeDirection(null, at('DANGER'))).toBe(0)
  })

  it('CSV는 BOM, 종목코드 보존, 쉼표가 든 기업명을 감싼다', () => {
    const report = {
      companies: [
        {
          corpCode: '00000001',
          corpName: '가나, 다라',
          stockCode: '005930',
          listingStatus: 'LISTED',
          before: { baseDate: '2026-11-01', score: 35, grade: 'WATCH' },
          after: { baseDate: '2026-11-08', score: 65, grade: 'DANGER' },
        },
      ],
      prices: [
        {
          corpCode: '00000001',
          corpName: '가나, 다라',
          tradeDate: '2026-11-06',
          closePrice: 800,
          weekChange: -20,
          threeMonthChange: null,
        },
      ],
      events: [{ corpCode: '00000001' }],
      memos: [],
    } as unknown as WeeklyReport

    const lines = toCsv(report).split('\r\n')
    expect(lines[0]!.startsWith('﻿기업명,종목코드')).toBe(true)
    expect(lines[1]).toBe('"가나, 다라","=""005930""",관심,35,위험,65,30,800,-20,,1,0')
  })
})
