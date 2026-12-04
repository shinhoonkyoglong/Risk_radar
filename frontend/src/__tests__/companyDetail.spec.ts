import { describe, expect, it } from 'vitest'

import type { RiskEvent, ScoreReason } from '@/api/types'
import { describeReason, formatChange, formatEok, groupEvents } from '@/views/companyDetail'

const reason = (change: Partial<ScoreReason>): ScoreReason => ({
  reasonCode: 'DEBT_RATIO_OVER',
  measuredValue: null,
  thresholdValue: null,
  baseScore: 15,
  decayFactor: 1,
  score: 15,
  applied: true,
  refRceptNo: null,
  refKey: null,
  eventDate: null,
  ...change,
})

describe('점수 근거 문장 (합의서 6-1)', () => {
  it('재무 근거는 측정값·기준·분기를 보여 준다', () => {
    expect(
      describeReason(reason({ measuredValue: 230, thresholdValue: 200, refKey: '2026Q3' }), []),
    ).toEqual({ text: '부채비율 230% (기준 200% 초과)', notes: ['2026년 3분기'] })
  })

  it('이벤트 근거는 사건일과 감소 여부를 보여 준다', () => {
    const event = reason({
      reasonCode: 'EVENT_EMBEZZLEMENT',
      eventDate: '2026-05-02',
      decayFactor: 0.5,
    })
    expect(describeReason(event, [])).toEqual({
      text: '횡령·배임 공시 (2026-05-02)',
      notes: ['6개월 경과로 감소'],
    })
  })

  it('주가 근거는 하락률을 소수 한 자리까지 보여 준다', () => {
    const price = reason({
      reasonCode: 'PRICE_DROP_3M',
      measuredValue: -45.3,
      thresholdValue: -40,
      refKey: '2026-08-27~2026-11-27',
    })
    expect(describeReason(price, [])).toEqual({
      text: '3개월 주가 -45.3% (기준 -40% 이하)',
      notes: ['2026-08-27 ~ 2026-11-27'],
    })
  })

  it('감사의견은 같은 보고서의 실제 의견을 쓰고, 못 찾으면 비적정으로 보여 준다', () => {
    const audit = reason({ reasonCode: 'AUDIT_NON_CLEAN', refRceptNo: '1', refKey: '2025' })
    const item = {
      fiscalYear: 2025,
      opinion: 'DISCLAIMER' as const,
      rceptNo: '1',
      disclosedDate: '2026-03-20',
    }
    expect(describeReason(audit, [item]).text).toBe('감사의견 의견거절')
    expect(describeReason(audit, [])).toEqual({
      text: '감사의견 비적정',
      notes: ['2025 사업연도'],
    })
  })

  it('모르는 코드는 코드 이름을 그대로 보여 준다', () => {
    expect(describeReason(reason({ reasonCode: 'SOMETHING_NEW' }), []).text).toBe('SOMETHING_NEW')
    expect(describeReason(reason({ reasonCode: 'EVENT_NEW' }), []).text).toBe('EVENT_NEW')
  })
})

describe('이벤트 묶기 (합의서 13장)', () => {
  const event = (rceptNo: string, change: Partial<RiskEvent> = {}): RiskEvent => ({
    rceptNo,
    eventType: 'EMBEZZLEMENT',
    severity: 'MEDIUM',
    eventDate: '2026-05-02',
    disclosedDate: '2026-05-02',
    status: 'ACTIVE',
    statusEffectiveDate: null,
    title: '횡령ㆍ배임혐의발생',
    ...change,
  })

  it('같은 날 같은 유형만 묶고, 철회된 것은 따로 둔다', () => {
    const groups = groupEvents([
      event('1'),
      event('2', { severity: 'HIGH' }),
      event('3', { status: 'WITHDRAWN' }),
      event('4', { eventDate: '2026-05-01' }),
      event('5', { eventType: 'LAWSUIT' }),
    ])

    expect(groups.map((g) => g.events.map((e) => e.rceptNo))).toEqual([
      ['1', '2'],
      ['3'],
      ['4'],
      ['5'],
    ])
    expect(groups[0]?.severity).toBe('HIGH')
  })
})

describe('숫자 표시', () => {
  it('없는 값은 0이 아니라 -로, 작은 금액은 소수로 보여 준다', () => {
    expect(formatEok(null)).toBe('-')
    expect(formatEok(50_000_000)).toBe('0.5')
    expect(formatEok(-123_456_000_000)).toBe('-1,235')
    expect(formatChange(null)).toBe('-')
    expect(formatChange(12.34)).toBe('+12.3%')
    expect(formatChange(-5)).toBe('-5%')
  })
})
