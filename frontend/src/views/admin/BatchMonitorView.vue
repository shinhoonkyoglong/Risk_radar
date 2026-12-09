<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'

import { batchApi } from '@/api/batch'
import { toApiError } from '@/api/http'
import type { BatchOverview, JobOverview, JobRun, JobStatus } from '@/api/types'
import { JOB_STATUSES } from '@/api/types'
import {
  acceptsPeriod,
  count,
  durationLabel,
  jobLabel,
  jobState,
  JOB_STATUS_LABELS,
  needsAttention,
  periodError,
  refreshInterval,
  shortDateTime,
} from './batchMonitor'

/** 배치 모니터링 (F212): Job 현황, 실행 이력, 수동 실행·재실행 */
const PAGE_SIZE = 20

const overview = ref<BatchOverview | null>(null)
const overviewError = ref<string | null>(null)

const runs = ref<JobRun[]>([])
const total = ref(0)
const runsLoading = ref(false)
const runsError = ref<string | null>(null)
const filter = reactive<{ jobName: string; status: JobStatus | ''; page: number }>({
  jobName: '',
  status: '',
  page: 0,
})
const totalPages = computed(() => Math.ceil(total.value / PAGE_SIZE))
const statusOptions: { value: JobStatus | ''; label: string }[] = [
  { value: '', label: '전체' },
  ...JOB_STATUSES.map((status) => ({ value: status, label: JOB_STATUS_LABELS[status] })),
]

function stateClass(status: JobStatus | null): string {
  return status ? status.toLowerCase() : 'none'
}

/** 실행 확인 중인 Job과 기간 입력 */
const confirming = ref<string | null>(null)
const period = reactive({ from: '', to: '' })
const periodMessage = computed(() => periodError(period.from, period.to))
const starting = ref(false)
const runMessage = ref<{ text: string; error: boolean } | null>(null)

let timer: number | undefined
let overviewRequest = 0
let runsRequest = 0

async function loadOverview() {
  const request = ++overviewRequest
  try {
    const next = await batchApi.overview()
    if (request === overviewRequest) {
      overview.value = next
      overviewError.value = null
    }
  } catch (error) {
    if (request === overviewRequest) {
      overviewError.value = toApiError(error).message
    }
  } finally {
    if (request === overviewRequest) {
      schedule()
    }
  }
}

/** 실행 중인 Job이 있으면 5초, 없으면 1분 뒤 다시 읽는다. 끝난 실행이 이력에 바로 보이도록 이력도 같이 */
function schedule() {
  window.clearTimeout(timer)
  timer = window.setTimeout(
    () => {
      if (document.hidden) {
        schedule()
        return
      }
      loadOverview()
      loadRuns()
    },
    refreshInterval(overview.value?.jobs ?? []),
  )
}

async function loadRuns() {
  const request = ++runsRequest
  runsLoading.value = true
  try {
    const result = await batchApi.runs({
      jobName: filter.jobName || undefined,
      status: filter.status || undefined,
      page: filter.page,
      size: PAGE_SIZE,
    })
    if (request === runsRequest) {
      runs.value = result.content
      total.value = result.totalElements
      runsError.value = null
    }
  } catch (error) {
    if (request === runsRequest) {
      runsError.value = toApiError(error).message
    }
  } finally {
    if (request === runsRequest) {
      runsLoading.value = false
    }
  }
}

watch(
  () => [filter.jobName, filter.status],
  () => {
    filter.page = 0
    loadRuns()
  },
)

function movePage(next: number) {
  filter.page = next
  loadRuns()
}

function showHistory(job: JobOverview) {
  filter.status = ''
  filter.jobName = job.jobName
  document.getElementById('runs-title')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function askRun(job: JobOverview) {
  confirming.value = job.jobName
  period.from = ''
  period.to = ''
  runMessage.value = null
}

async function run(job: JobOverview) {
  if (periodMessage.value) {
    return
  }
  starting.value = true
  try {
    await batchApi.run(
      job.jobName,
      acceptsPeriod(job.jobName)
        ? { from: period.from || undefined, to: period.to || undefined }
        : undefined,
    )
    job.running = true
    confirming.value = null
    runMessage.value = { text: `${jobLabel(job.jobName)} 실행을 시작했어요.`, error: false }
    schedule()
  } catch (error) {
    runMessage.value = { text: toApiError(error).message, error: true }
  } finally {
    starting.value = false
  }
}

onMounted(() => {
  loadOverview()
  loadRuns()
})

onUnmounted(() => {
  window.clearTimeout(timer)
  overviewRequest++
  runsRequest++
})
</script>

<template>
  <section class="batch">
    <div class="page-head">
      <h1>배치 모니터링</h1>
      <span v-if="overview" class="hint">
        {{ overview.schedulerEnabled ? '정기 실행 켜짐' : '정기 실행 꺼짐 · 필요할 때 직접 실행' }}
      </span>
    </div>

    <p v-if="overviewError" class="error-text wrap-anywhere" role="alert">{{ overviewError }}</p>

    <template v-if="overview">
      <div v-if="overview.alerts.length" class="alert" role="status">
        <strong>데이터 확인 필요</strong>
        <ul>
          <li v-for="alert in overview.alerts" :key="alert">{{ alert }}</li>
        </ul>
      </div>

      <section class="jobs-section" aria-labelledby="jobs-title">
        <div class="section-head">
          <h2 id="jobs-title">Job 현황</h2>
          <span class="hint"
            >실패·보류는 빨간 줄. 최근 실패는 {{ overview.failureWindowDays }}일 기준</span
          >
        </div>
        <p v-if="runMessage" :class="runMessage.error ? 'error-text' : 'run-message'" role="status">
          {{ runMessage.text }}
        </p>

        <div class="table-wrap">
          <table class="data-table jobs">
            <thead>
              <tr>
                <th scope="col">Job</th>
                <th scope="col">상태</th>
                <th scope="col">마지막 실행</th>
                <th scope="col" class="num">읽음 · 저장 · 실패</th>
                <th scope="col">마지막 성공</th>
                <th scope="col" class="num">최근 실패</th>
                <th scope="col"><span class="sr-only">동작</span></th>
              </tr>
            </thead>
            <tbody v-for="job in overview.jobs" :key="job.jobName">
              <tr :class="{ attention: needsAttention(job) }">
                <td>
                  <strong class="job-name">{{ jobLabel(job.jobName) }}</strong>
                  <span class="job-meta">{{ job.schedule ?? '필요할 때 직접 실행' }}</span>
                </td>
                <td>
                  <span class="state" :class="stateClass(jobState(job))">
                    {{ jobState(job) ? JOB_STATUS_LABELS[jobState(job)!] : '기록 없음' }}
                  </span>
                </td>
                <td>
                  <template v-if="job.lastRun">
                    <time :datetime="job.lastRun.startedAt">{{
                      shortDateTime(job.lastRun.startedAt)
                    }}</time>
                    <span v-if="job.lastRun.durationSeconds !== null" class="faint">
                      · {{ durationLabel(job.lastRun.durationSeconds) }}</span
                    >
                  </template>
                  <span v-else class="faint">-</span>
                </td>
                <td class="num">
                  <template v-if="job.lastRun">
                    {{ count(job.lastRun.readCount) }} · {{ count(job.lastRun.writeCount) }} ·
                    <span :class="{ bad: job.lastRun.failCount > 0 }">{{
                      count(job.lastRun.failCount)
                    }}</span>
                  </template>
                  <span v-else class="faint">-</span>
                </td>
                <td>
                  <time v-if="job.lastSuccessAt" :datetime="job.lastSuccessAt">{{
                    shortDateTime(job.lastSuccessAt)
                  }}</time>
                  <span v-else class="faint">없음</span>
                </td>
                <td class="num" :class="{ bad: job.recentFailures > 0 }">
                  {{ job.recentFailures }}회
                </td>
                <td class="actions">
                  <button
                    type="button"
                    class="btn"
                    :class="{
                      'btn-primary': jobState(job) === 'FAILED' || jobState(job) === 'HELD',
                    }"
                    :disabled="jobState(job) === 'RUNNING' || confirming === job.jobName"
                    @click="askRun(job)"
                  >
                    {{
                      jobState(job) === 'FAILED' || jobState(job) === 'HELD' ? '다시 실행' : '실행'
                    }}
                  </button>
                  <button type="button" class="link" @click="showHistory(job)">이력</button>
                </td>
              </tr>
              <tr
                v-if="job.lastRun?.message"
                class="message-row"
                :class="{ attention: needsAttention(job) }"
              >
                <td colspan="7" class="message wrap-anywhere">{{ job.lastRun.message }}</td>
              </tr>
              <tr v-if="confirming === job.jobName" class="confirm-row">
                <td colspan="7">
                  <div class="confirm">
                    <strong>{{ jobLabel(job.jobName) }} 실행</strong>
                    <span v-if="!acceptsPeriod(job.jobName)" class="faint">
                      기간 없이 상장 기업 목록 전체를 다시 받아요.
                    </span>
                    <template v-else>
                      <label>
                        <span>시작일</span>
                        <input v-model="period.from" type="date" />
                      </label>
                      <label>
                        <span>종료일</span>
                        <input v-model="period.to" type="date" />
                      </label>
                      <span class="faint">비우면 기본 기간</span>
                    </template>
                    <span v-if="periodMessage" class="error-text">{{ periodMessage }}</span>
                    <span class="confirm-buttons">
                      <button
                        type="button"
                        class="btn btn-primary"
                        :disabled="starting || !!periodMessage"
                        @click="run(job)"
                      >
                        실행
                      </button>
                      <button type="button" class="btn" @click="confirming = null">취소</button>
                    </span>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
    <p v-else-if="!overviewError" class="faint loading" aria-busy="true">불러오는 중…</p>

    <section class="runs-section" aria-labelledby="runs-title">
      <div class="section-head">
        <h2 id="runs-title">실행 이력</h2>
        <span class="hint">{{ total.toLocaleString('ko-KR') }}건</span>
      </div>

      <div class="filters">
        <div class="chips" role="group" aria-label="상태">
          <button
            v-for="option in statusOptions"
            :key="option.value"
            type="button"
            class="chip"
            :class="{ on: filter.status === option.value }"
            :aria-pressed="filter.status === option.value"
            @click="filter.status = option.value"
          >
            {{ option.label }}
          </button>
        </div>
        <label class="job-filter">
          <span class="sr-only">Job</span>
          <select v-model="filter.jobName">
            <option value="">모든 Job</option>
            <option v-for="job in overview?.jobs ?? []" :key="job.jobName" :value="job.jobName">
              {{ jobLabel(job.jobName) }}
            </option>
          </select>
        </label>
      </div>

      <p v-if="runsError" class="error-text wrap-anywhere" role="alert">{{ runsError }}</p>
      <p v-else-if="!runsLoading && runs.length === 0" class="empty">
        조건에 맞는 실행 기록이 없어요.
      </p>
      <div v-else class="table-wrap" :aria-busy="runsLoading">
        <table class="data-table runs">
          <thead>
            <tr>
              <th scope="col">시작</th>
              <th scope="col">Job</th>
              <th scope="col">상태</th>
              <th scope="col" class="num">걸린 시간</th>
              <th scope="col" class="num">읽음</th>
              <th scope="col" class="num">저장</th>
              <th scope="col" class="num">실패</th>
              <th scope="col">메시지</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in runs" :key="row.id">
              <td>
                <time :datetime="row.startedAt">{{ shortDateTime(row.startedAt) }}</time>
              </td>
              <td>{{ jobLabel(row.jobName) }}</td>
              <td>
                <span class="state" :class="stateClass(row.status)">
                  {{ JOB_STATUS_LABELS[row.status] }}
                </span>
              </td>
              <td class="num">{{ durationLabel(row.durationSeconds) }}</td>
              <td class="num">{{ count(row.readCount) }}</td>
              <td class="num">{{ count(row.writeCount) }}</td>
              <td class="num" :class="{ bad: row.failCount > 0 }">{{ count(row.failCount) }}</td>
              <td class="message-cell">
                <span class="clamp wrap-anywhere" :title="row.message ?? undefined">{{
                  row.message ?? ''
                }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <nav v-if="totalPages > 1" class="pager" aria-label="실행 이력 페이지">
        <button
          type="button"
          class="btn"
          :disabled="filter.page === 0 || runsLoading"
          @click="movePage(filter.page - 1)"
        >
          이전
        </button>
        <span class="faint">{{ filter.page + 1 }} / {{ totalPages }}</span>
        <button
          type="button"
          class="btn"
          :disabled="filter.page + 1 >= totalPages || runsLoading"
          @click="movePage(filter.page + 1)"
        >
          다음
        </button>
      </nav>
    </section>
  </section>
</template>

<style scoped>
.batch {
  display: flex;
  flex-direction: column;
}

h1,
h2,
p {
  margin: 0;
}

h2 {
  font-size: 16px;
}

.hint,
.faint {
  color: var(--color-text-faint);
}

.hint {
  font-size: 13px;
}

.error-text {
  margin-top: var(--space-4);
}

.loading {
  padding: var(--space-6) 0;
}

/* 데이터 지연·보류: 상단 상태 줄과 같은 모양 */
.alert {
  margin-top: var(--space-4);
  padding: var(--space-3) var(--space-4);
  border-left: 3px solid var(--grade-caution);
  background: #fdf3ea;
}

.alert ul {
  margin: var(--space-1) 0 0;
  padding-left: 18px;
  color: var(--color-text-muted);
}

.jobs-section,
.runs-section {
  margin-top: var(--space-8);
}

.section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.run-message {
  margin-bottom: var(--space-3);
  color: var(--color-primary);
}

.table-wrap {
  position: relative; /* 안의 .sr-only가 화면 폭을 밀어내지 않도록 */
  overflow-x: auto;
}

.data-table td,
.data-table th {
  white-space: nowrap;
}

/* 공통 표는 숫자 칸 오른쪽 여백이 0이라, 숫자 칸이 여러 개 이어지는 이 화면에서는 간격을 둔다 */
.data-table .num {
  padding-right: var(--space-2);
}

.data-table .num + td:not(.num),
.data-table .num + th:not(.num) {
  padding-left: var(--space-4);
}

.job-name {
  display: block;
  font-weight: 600;
}

.job-meta {
  color: var(--color-text-faint);
  font-size: 12px;
}

/* 상태: 점 + 글자 */
.state {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-text-muted);
}

.state::before {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--color-border);
  content: '';
}

.state.success::before {
  background: var(--grade-normal);
}

.state.failed {
  color: var(--color-danger);
  font-weight: 600;
}

.state.failed::before {
  background: var(--color-danger);
}

.state.held {
  color: var(--grade-caution);
  font-weight: 600;
}

.state.held::before {
  background: var(--grade-caution);
}

.state.running {
  color: var(--color-primary);
}

.state.running::before {
  background: var(--color-primary);
  animation: pulse 1.2s ease-in-out infinite;
}

@keyframes pulse {
  50% {
    opacity: 0.3;
  }
}

@media (prefers-reduced-motion: reduce) {
  .state.running::before {
    animation: none;
  }
}

/* 실패·보류 Job: 왼쪽 빨간 줄 (대시보드 위험 공시와 같은 표시) */
.jobs tr.attention > td:first-child {
  box-shadow: inset 3px 0 0 var(--color-danger);
  padding-left: var(--space-3);
}

.jobs td:first-child,
.jobs th:first-child {
  padding-left: var(--space-3);
}

/* 메시지 줄은 위 줄과 한 덩어리로 보이게 */
.jobs tr:has(+ .message-row) > td {
  border-bottom: none;
  padding-bottom: 2px;
}

.message-row td {
  padding-top: 0;
  color: var(--color-text-muted);
  font-size: 12px;
  white-space: normal;
}

.message-row.attention td {
  box-shadow: inset 3px 0 0 var(--color-danger);
}

.bad {
  color: var(--color-danger);
  font-weight: 600;
}

.actions {
  text-align: right;
}

.actions .btn {
  min-height: 30px;
  padding: 0 var(--space-3);
}

.link {
  margin-left: var(--space-2);
  padding: 0;
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.confirm-row td {
  background: var(--color-subtle);
  white-space: normal;
}

.confirm {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-4);
}

.confirm label {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
  font-size: 13px;
}

.confirm .error-text {
  margin: 0;
}

.confirm-buttons {
  display: inline-flex;
  gap: var(--space-2);
  margin-left: auto;
}

input[type='date'],
select {
  min-height: 30px;
  padding: 0 var(--space-2);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
  font: inherit;
}

/* 이력 조건: 기업 목록과 같은 연한 바탕 한 칸 */
.filters {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius);
  background: var(--color-subtle);
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.chip {
  min-height: 30px;
  padding: 0 var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
  color: var(--color-text);
  font: inherit;
  cursor: pointer;
}

.chip:hover:not(.on) {
  border-color: var(--color-text-faint);
}

.chip.on {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: #fff;
}

.empty {
  padding: var(--space-4) 0;
  border-top: 1px solid var(--color-border);
  color: var(--color-text-muted);
}

.message-cell {
  color: var(--color-text-muted);
  font-size: 12px;
}

/* 긴 메시지는 두 줄까지만, 전체는 실행 기록에서 */
.clamp {
  display: -webkit-box;
  min-width: 240px;
  max-width: 420px;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  white-space: normal;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-4);
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}
</style>
