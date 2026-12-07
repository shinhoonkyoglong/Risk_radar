import { describe, expect, it } from 'vitest'

import type { JobOverview, JobRun } from '@/api/types'
import {
  acceptsPeriod,
  durationLabel,
  jobLabel,
  jobState,
  needsAttention,
  periodError,
  refreshInterval,
  shortDateTime,
} from '@/views/admin/batchMonitor'

function run(overrides: Partial<JobRun> = {}): JobRun {
  return {
    id: 1,
    jobName: 'RISK_SCORE',
    status: 'SUCCESS',
    startedAt: '2026-12-07T08:10:41+09:00',
    endedAt: '2026-12-07T08:12:00+09:00',
    durationSeconds: 79,
    readCount: 249,
    writeCount: 249,
    failCount: 0,
    message: null,
    ...overrides,
  }
}

function job(overrides: Partial<JobOverview> = {}): JobOverview {
  return {
    jobName: 'RISK_SCORE',
    schedule: '매일 08:10',
    running: false,
    lastRun: run(),
    lastSuccessAt: '2026-12-07T08:10:41+09:00',
    recentFailures: 0,
    ...overrides,
  }
}

describe('배치 모니터링 표시', () => {
  it('걸린 시간을 읽기 쉽게 바꾼다', () => {
    expect(durationLabel(null)).toBe('-')
    expect(durationLabel(0)).toBe('0초')
    expect(durationLabel(59)).toBe('59초')
    expect(durationLabel(120)).toBe('2분')
    expect(durationLabel(125)).toBe('2분 5초')
    expect(durationLabel(3600)).toBe('1시간')
    expect(durationLabel(3700)).toBe('1시간 1분')
  })

  it('시각은 월/일 시:분으로 줄인다', () => {
    expect(shortDateTime('2026-12-07T08:10:41+09:00')).toBe('12/07 08:10')
  })

  it('모르는 Job은 이름을 그대로 쓴다', () => {
    expect(jobLabel('STOCK_PRICE_COLLECT')).toBe('주가 수집')
    expect(jobLabel('NEW_JOB')).toBe('NEW_JOB')
  })
})

describe('Job 상태', () => {
  it('서버가 실행 중이라고 하면 마지막 결과보다 실행 중을 먼저 보여 준다', () => {
    expect(jobState(job({ running: true, lastRun: run({ status: 'FAILED' }) }))).toBe('RUNNING')
    expect(jobState(job({ lastRun: run({ status: 'HELD' }) }))).toBe('HELD')
    expect(jobState(job({ lastRun: null }))).toBeNull()
  })

  it('마지막이 실패·보류이거나 최근 실패가 있으면 확인이 필요하다', () => {
    expect(needsAttention(job())).toBe(false)
    expect(needsAttention(job({ lastRun: run({ status: 'FAILED' }) }))).toBe(true)
    expect(needsAttention(job({ lastRun: run({ status: 'HELD' }) }))).toBe(true)
    expect(needsAttention(job({ recentFailures: 1 }))).toBe(true)
    expect(needsAttention(job({ lastRun: null }))).toBe(false)
  })

  it('실행 중인 Job이 있으면 5초마다, 없으면 1분마다 다시 읽는다', () => {
    expect(refreshInterval([job(), job({ running: true })])).toBe(5_000)
    expect(refreshInterval([job({ lastRun: run({ status: 'RUNNING', endedAt: null }) })])).toBe(
      5_000,
    )
    expect(refreshInterval([job()])).toBe(60_000)
    expect(refreshInterval([])).toBe(60_000)
  })

  it('기간은 시작일이 종료일보다 늦으면 막는다', () => {
    expect(periodError('', '')).toBeNull()
    expect(periodError('2026-12-01', '')).toBeNull()
    expect(periodError('2026-12-01', '2026-12-07')).toBeNull()
    expect(periodError('2026-12-07', '2026-12-01')).toBe('시작일이 종료일보다 늦어요.')
  })

  it('기업 마스터는 기간을 받지 않는다', () => {
    expect(acceptsPeriod('COMPANY_MASTER')).toBe(false)
    expect(acceptsPeriod('STOCK_PRICE_COLLECT')).toBe(true)
    expect(acceptsPeriod('BACKTEST')).toBe(true)
  })
})
