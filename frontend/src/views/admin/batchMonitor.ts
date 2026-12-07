import type { JobOverview, JobStatus } from '@/api/types'

/** Job 이름 → 화면 이름. 모르는 Job은 이름을 그대로 쓴다 */
const JOB_LABELS: Record<string, string> = {
  DISCLOSURE_COLLECT: '공시 수집',
  FINANCIAL_COLLECT: '재무·감사의견 수집',
  RISK_SCORE: '리스크 점수',
  STOCK_PRICE_COLLECT: '주가 수집',
  COMPANY_MASTER: '기업 마스터',
  BACKTEST: '백테스트',
}

export function jobLabel(jobName: string): string {
  return JOB_LABELS[jobName] ?? jobName
}

export const JOB_STATUS_LABELS: Record<JobStatus, string> = {
  RUNNING: '실행 중',
  SUCCESS: '성공',
  FAILED: '실패',
  HELD: '보류',
}

/** 걸린 시간: 59 → "59초", 125 → "2분 5초", 3700 → "1시간 1분". 실행 중(null)이면 "-" */
export function durationLabel(seconds: number | null): string {
  if (seconds === null) {
    return '-'
  }
  if (seconds < 60) {
    return `${seconds}초`
  }
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  if (hours > 0) {
    return minutes > 0 ? `${hours}시간 ${minutes}분` : `${hours}시간`
  }
  const rest = seconds % 60
  return rest > 0 ? `${minutes}분 ${rest}초` : `${minutes}분`
}

/** "2026-12-07T08:10:41+09:00" → "12/07 08:10" */
export function shortDateTime(value: string): string {
  return `${value.slice(5, 7)}/${value.slice(8, 10)} ${value.slice(11, 16)}`
}

/** 1,234 */
export function count(value: number): string {
  return value.toLocaleString('ko-KR')
}

/**
 * Job 카드 상태. 지금 실행 중이면 RUNNING, 아니면 마지막 실행 결과, 기록이 없으면 null.
 * 마지막 기록이 RUNNING인데 서버는 실행 중이 아니라고 하면(다른 서버·명령줄 실행) 기록대로 RUNNING으로 둔다
 */
export function jobState(job: JobOverview): JobStatus | null {
  if (job.running) {
    return 'RUNNING'
  }
  return job.lastRun?.status ?? null
}

/** 관리자가 봐야 할 Job: 마지막 실행이 실패·보류이거나 최근 실패가 있음 */
export function needsAttention(job: JobOverview): boolean {
  const state = jobState(job)
  return state === 'FAILED' || state === 'HELD' || job.recentFailures > 0
}

/** 실행 중인 Job이 있으면 자주, 없으면 드물게 다시 읽는다 (ms) */
export function refreshInterval(jobs: JobOverview[]): number {
  return jobs.some((job) => jobState(job) === 'RUNNING') ? 5_000 : 60_000
}

/** 기간(from·to)을 쓰지 않는 Job. 기업 마스터는 늘 전체 목록을 다시 받는다 (PipelineJobConfig: service.run()) */
const JOBS_WITHOUT_PERIOD = new Set(['COMPANY_MASTER'])

export function acceptsPeriod(jobName: string): boolean {
  return !JOBS_WITHOUT_PERIOD.has(jobName)
}

/** 기간 지정 실행 값 검사. 문제가 없으면 null, 있으면 화면에 보일 문구 */
export function periodError(from: string, to: string): string | null {
  if (from && to && from > to) {
    return '시작일이 종료일보다 늦어요.'
  }
  return null
}
