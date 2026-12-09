import { api } from './http'
import type { BatchOverview, JobRun, JobStatus, PageResponse } from './types'

/** 관리자 배치 모니터링 (F212, 합의서 9장) */
export const batchApi = {
  overview: () => api.get<BatchOverview>('/admin/batch/jobs'),
  runs: (params: { jobName?: string; status?: JobStatus; page: number; size: number }) =>
    api.get<PageResponse<JobRun>>('/admin/batch/jobs/runs', { params }),
  /** 백그라운드 실행. 같은 Job이 실행 중이면 409 */
  run: (jobName: string, period?: { from?: string; to?: string }) =>
    api.post<{ jobName: string; running: boolean }>(
      `/admin/batch/jobs/${encodeURIComponent(jobName)}/runs`,
      undefined,
      { params: period },
    ),
}
