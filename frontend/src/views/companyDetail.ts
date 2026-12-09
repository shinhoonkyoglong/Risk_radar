import {
  SEVERITIES,
  type AuditOpinionItem,
  type EventType,
  type RiskEvent,
  type ScoreReason,
  type Severity,
} from '@/api/types'
import { AUDIT_OPINION_LABELS, EVENT_TYPE_LABELS } from '@/constants/labels'

/** 계산할 수 없는 값(null)은 0이 아니라 "-"로 보인다 */
export const NO_VALUE = '-'

export function formatPercent(value: number | null): string {
  return value == null
    ? NO_VALUE
    : `${value.toLocaleString('ko-KR', { maximumFractionDigits: 1 })}%`
}

/** 증감률: 늘었으면 +를 붙인다 */
export function formatChange(value: number | null): string {
  return value != null && value > 0 ? `+${formatPercent(value)}` : formatPercent(value)
}

/** 원 → 억원. 1억 미만도 0으로 보이지 않게 소수 한 자리까지 쓴다 */
export function formatEok(won: number | null): string {
  if (won == null) {
    return NO_VALUE
  }
  const eok = won / 100_000_000
  return eok.toLocaleString('ko-KR', { maximumFractionDigits: Math.abs(eok) < 10 ? 1 : 0 })
}

/** DART 공시 원문 */
export function dartUrl(rceptNo: string): string {
  return `https://dart.fss.or.kr/dsaf001/main.do?rcpNo=${encodeURIComponent(rceptNo)}`
}

/**
 * 점수 근거를 문장으로 바꾼다 (합의서 6-1). 점수(+15)와 원문 링크는 화면이 따로 붙인다.
 * 모르는 코드는 코드 이름을 그대로 보여, 점수 엔진이 코드를 먼저 늘려도 근거가 사라지지 않게 한다.
 */
export function describeReason(
  reason: ScoreReason,
  audits: AuditOpinionItem[],
): { text: string; notes: string[] } {
  const measured = reason.measuredValue
  const threshold = reason.thresholdValue
  const quarter = quarterLabel(reason.refKey)
  const period = reason.refKey?.includes('~') ? reason.refKey.replace('~', ' ~ ') : null
  const result = (text: string, ...notes: (string | null)[]) => ({
    text,
    notes: notes.filter((n): n is string => n != null),
  })

  switch (reason.reasonCode) {
    case 'DEBT_RATIO_OVER':
      return result(
        `부채비율 ${formatPercent(measured)} (기준 ${formatPercent(threshold)} 초과)`,
        quarter,
      )
    case 'CONSECUTIVE_OPERATING_LOSS':
      return result(
        `${measured ?? NO_VALUE}분기 연속 영업손실 (기준 ${threshold ?? NO_VALUE}분기 이상)`,
        quarter,
      )
    case 'CAPITAL_IMPAIRMENT_PARTIAL':
      return result('부분 자본잠식', quarter)
    case 'CAPITAL_IMPAIRMENT_FULL':
      return result('완전 자본잠식', quarter)
    case 'AUDIT_NON_CLEAN': {
      const audit = audits.find((a) => a.rceptNo === reason.refRceptNo)
      const year = audit?.fiscalYear ?? reason.refKey
      return result(
        `감사의견 ${audit ? AUDIT_OPINION_LABELS[audit.opinion] : '비적정'}`,
        year ? `${year} 사업연도` : null,
      )
    }
    case 'PRICE_DROP_3M':
      return result(
        `3개월 주가 ${formatPercent(measured)} (기준 ${formatPercent(threshold)} 이하)`,
        period,
      )
    case 'MARKET_CAP_DROP':
      return result(
        `시가총액 ${formatPercent(measured)} (기준 ${formatPercent(threshold)} 이하)`,
        period,
      )
    case 'FUNDING_REPEAT':
      return result(
        `자금조달·최대주주 변경 ${measured ?? NO_VALUE}건 반복 (기준 ${threshold ?? NO_VALUE}건 이상)`,
        period,
      )
  }

  const eventLabel = reason.reasonCode.startsWith('EVENT_')
    ? EVENT_TYPE_LABELS[reason.reasonCode.slice('EVENT_'.length) as EventType]
    : undefined
  if (!eventLabel) {
    return result(reason.reasonCode)
  }
  return result(
    `${eventLabel} 공시${reason.eventDate ? ` (${reason.eventDate})` : ''}`,
    reason.decayFactor < 1 ? '6개월 경과로 감소' : null,
  )
}

/** "2026Q3" → "2026년 3분기" */
function quarterLabel(refKey: string | null): string | null {
  const match = refKey?.match(/^(\d{4})Q([1-4])$/)
  return match ? `${match[1]}년 ${match[2]}분기` : null
}

export interface EventGroup {
  key: string
  /** 날짜·유형·상태는 묶음 안에서 같다 */
  first: RiskEvent
  /** 묶음에서 가장 높은 심각도 */
  severity: Severity
  events: RiskEvent[]
}

/**
 * 같은 날 같은 유형은 한 줄로 묶는다. 회사 공시와 거래소 공시가 각각 이벤트가 되기 때문이다 (합의서 13장).
 * 철회된 것과 유효한 것은 섞지 않는다. 받은 순서(최근 사건부터)는 그대로 둔다.
 */
export function groupEvents(events: RiskEvent[]): EventGroup[] {
  const groups = new Map<string, EventGroup>()
  for (const event of events) {
    const key = `${event.eventDate}|${event.eventType}|${event.status}`
    const group = groups.get(key)
    if (group) {
      group.events.push(event)
      if (SEVERITIES.indexOf(event.severity) < SEVERITIES.indexOf(group.severity)) {
        group.severity = event.severity
      }
    } else {
      groups.set(key, { key, first: event, severity: event.severity, events: [event] })
    }
  }
  return [...groups.values()]
}
