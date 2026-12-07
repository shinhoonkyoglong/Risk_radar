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
  document.getElementById('runs-title')?.scrollIntoView({ behavior: 'smooth' })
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
    <h1>배치 모니터링</h1>

    <p v-if="overviewError" class="error-text" role="alert">{{ overviewError }}</p>

    <template v-if="overview">
      <p v-if="!overview.schedulerEnabled" class="notice">
        이 서버는 정기 실행이 꺼져 있어요. 자동 수집은 dev 서버에서만 돌고, 여기서는 필요할 때 직접
        실행해요.
      </p>
      <div v-if="overview.alerts.length" class="notice warning" role="status">
        <strong>데이터 확인 필요</strong>
        <ul>
          <li v-for="alert in overview.alerts" :key="alert">{{ alert }}</li>
        </ul>
      </div>
      <p v-if="runMessage" :class="runMessage.error ? 'error-text' : 'muted'" role="status">
        {{ runMessage.text }}
      </p>

      <ul class="jobs" aria-label="Job 현황">
        <li
          v-for="job in overview.jobs"
          :key="job.jobName"
          class="card job"
          :class="{ attention: needsAttention(job) }"
        >
          <div class="job-head">
            <h2>{{ jobLabel(job.jobName) }}</h2>
            <span
              class="state"
              :class="(jobState(job) ?? 'none').toLowerCase()"
              :aria-label="`상태: ${jobState(job) ? JOB_STATUS_LABELS[jobState(job)!] : '기록 없음'}`"
            >
              {{ jobState(job) ? JOB_STATUS_LABELS[jobState(job)!] : '기록 없음' }}
            </span>
          </div>
          <p class="muted small">
            <code>{{ job.jobName }}</code> · {{ job.schedule ?? '필요할 때 직접 실행' }}
          </p>

          <dl v-if="job.lastRun">
            <div>
              <dt>마지막 실행</dt>
              <dd>
                <time :datetime="job.lastRun.startedAt">{{
                  shortDateTime(job.lastRun.startedAt)
                }}</time>
                ({{ durationLabel(job.lastRun.durationSeconds) }})
              </dd>
            </div>
            <div>
              <dt>읽음 · 저장 · 실패</dt>
              <dd class="num">
                {{ count(job.lastRun.readCount) }} · {{ count(job.lastRun.writeCount) }} ·
                <span :class="{ bad: job.lastRun.failCount > 0 }">{{
                  count(job.lastRun.failCount)
                }}</span>
              </dd>
            </div>
            <div>
              <dt>마지막 성공</dt>
              <dd>
                <time v-if="job.lastSuccessAt" :datetime="job.lastSuccessAt">
                  {{ shortDateTime(job.lastSuccessAt) }}
                </time>
                <span v-else class="bad">없음</span>
              </dd>
            </div>
            <div>
              <dt>최근 {{ overview.failureWindowDays }}일 실패</dt>
              <dd :class="{ bad: job.recentFailures > 0 }">{{ job.recentFailures }}회</dd>
            </div>
          </dl>
          <p v-else class="muted small">아직 실행한 적이 없어요.</p>

          <p v-if="job.lastRun?.message" class="message" :title="job.lastRun.message">
            {{ job.lastRun.message }}
          </p>

          <div v-if="confirming === job.jobName" class="confirm">
            <p v-if="!acceptsPeriod(job.jobName)" class="small muted">
              기간 없이 상장 기업 목록 전체를 다시 받아요.
            </p>
            <fieldset v-else>
              <legend class="small muted">기간 (비우면 기본값)</legend>
              <label>
                <span class="small">시작일</span>
                <input v-model="period.from" type="date" />
              </label>
              <label>
                <span class="small">종료일</span>
                <input v-model="period.to" type="date" />
              </label>
            </fieldset>
            <p v-if="periodMessage" class="error-text small">{{ periodMessage }}</p>
            <div class="actions">
              <button
                type="button"
                class="btn btn-primary"
                :disabled="starting || !!periodMessage"
                @click="run(job)"
              >
                실행
              </button>
              <button type="button" class="btn" @click="confirming = null">취소</button>
            </div>
          </div>
          <div v-else class="actions">
            <button
              type="button"
              class="btn"
              :class="{ 'btn-primary': jobState(job) === 'FAILED' || jobState(job) === 'HELD' }"
              :disabled="jobState(job) === 'RUNNING'"
              @click="askRun(job)"
            >
              {{
                jobState(job) === 'FAILED' || jobState(job) === 'HELD' ? '다시 실행' : '지금 실행'
              }}
            </button>
            <button type="button" class="btn" @click="showHistory(job)">이력 보기</button>
          </div>
        </li>
      </ul>
    </template>
    <p v-else-if="!overviewError" class="muted" aria-busy="true">불러오는 중…</p>

    <section class="card" aria-labelledby="runs-title">
      <div class="runs-head">
        <h2 id="runs-title">실행 이력</h2>
        <div class="filters">
          <label>
            <span class="small muted">Job</span>
            <select v-model="filter.jobName">
              <option value="">전체</option>
              <option v-for="job in overview?.jobs ?? []" :key="job.jobName" :value="job.jobName">
                {{ jobLabel(job.jobName) }}
              </option>
            </select>
          </label>
          <label>
            <span class="small muted">상태</span>
            <select v-model="filter.status">
              <option value="">전체</option>
              <option v-for="status in JOB_STATUSES" :key="status" :value="status">
                {{ JOB_STATUS_LABELS[status] }}
              </option>
            </select>
          </label>
        </div>
      </div>

      <p v-if="runsError" class="error-text" role="alert">{{ runsError }}</p>
      <p v-else-if="!runsLoading && runs.length === 0" class="muted">
        조건에 맞는 실행 기록이 없어요.
      </p>
      <div v-else class="table-wrap" :aria-busy="runsLoading">
        <table>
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
                <span class="state" :class="row.status.toLowerCase()">
                  {{ JOB_STATUS_LABELS[row.status] }}
                </span>
              </td>
              <td class="num">{{ durationLabel(row.durationSeconds) }}</td>
              <td class="num">{{ count(row.readCount) }}</td>
              <td class="num">{{ count(row.writeCount) }}</td>
              <td class="num" :class="{ bad: row.failCount > 0 }">{{ count(row.failCount) }}</td>
              <td class="message-cell" :title="row.message ?? undefined">
                {{ row.message ?? '' }}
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
        <span class="muted">{{ filter.page + 1 }} / {{ totalPages }}</span>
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
  gap: var(--space-4);
}

h1,
h2,
p {
  margin: 0;
}

h2 {
  font-size: 16px;
}

.small {
  font-size: 13px;
}

.notice {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  background: var(--color-surface);
  color: var(--color-text-muted);
}

.notice.warning {
  background: #fff6e5;
  color: var(--color-text);
}

.notice ul {
  margin: var(--space-1) 0 0;
  padding-left: 20px;
}

.jobs {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: var(--space-4);
  margin: 0;
  padding: 0;
  list-style: none;
}

.job {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.job.attention {
  border-color: var(--color-danger);
}

.job-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.state {
  display: inline-block;
  padding: 2px var(--space-2);
  border-radius: 999px;
  background: var(--color-bg);
  color: var(--color-text-muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.state.success {
  background: #e7f4ec;
  color: var(--grade-normal);
}

.state.failed {
  background: #fbe9e7;
  color: var(--color-danger);
}

.state.held {
  background: #fdf0e3;
  color: #a85414;
}

.state.running {
  background: #e6eef8;
  color: var(--color-primary);
}

dl {
  display: grid;
  gap: var(--space-1);
  margin: 0;
}

dl > div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}

dt {
  color: var(--color-text-muted);
  font-size: 13px;
}

dd {
  margin: 0;
  text-align: right;
}

.num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.bad {
  color: var(--color-danger);
  font-weight: 600;
}

.message {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  color: var(--color-text-muted);
  font-size: 13px;
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: auto;
  padding-top: var(--space-2);
}

.confirm {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: auto;
}

fieldset {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  border: 0;
}

fieldset label,
.filters label {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

input[type='date'],
select {
  padding: var(--space-1) var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  background: var(--color-surface);
  font: inherit;
}

.runs-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.filters {
  display: flex;
  gap: var(--space-3);
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  white-space: nowrap;
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--color-border);
  text-align: left;
}

thead th {
  color: var(--color-text-muted);
  font-size: 13px;
}

.message-cell {
  max-width: 360px;
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: 13px;
  text-overflow: ellipsis;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-4);
}
</style>
