<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'

import { toApiError } from '@/api/http'
import { reportApi } from '@/api/report'
import { RISK_GRADES, type WeeklyReport } from '@/api/types'
import GradeBadge from '@/components/GradeBadge.vue'
import {
  AUDIT_OPINION_LABELS,
  CAPITAL_IMPAIRMENT_LABELS,
  EVENT_TYPE_LABELS,
  RISK_GRADE_LABELS,
  SEVERITY_LABELS,
} from '@/constants/labels'
import { dartUrl, describeReason, formatPercent } from './companyDetail'
import {
  addDays,
  gradeDirection,
  gradeText,
  hasNextWeek,
  percent,
  shortDate,
  signed,
  toCsv,
  weekLabel,
} from './weeklyReport'

// 주간 리포트 (F216): 담당 기업의 한 주 변화
const route = useRoute()
const router = useRouter()

const report = ref<WeeklyReport | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const today = new Date().toLocaleDateString('sv-SE') // yyyy-MM-dd (로컬 날짜)

const changes = computed(() =>
  (report.value?.changes ?? []).map((change) => ({
    ...change,
    direction: gradeDirection(change.before, change.after),
    reasons: change.reasons.map((reason) => {
      const shown = reason.after ?? reason.before!
      return {
        ...reason,
        ...describeReason(shown, change.auditOpinions),
        status: !reason.before
          ? '새로 반영'
          : !reason.after
            ? '빠짐'
            : `${reason.before.applied ? reason.before.score : 0}점 → ${reason.after.applied ? reason.after.score : 0}점`,
      }
    }),
  })),
)

let seq = 0
async function load(date: string | undefined) {
  const mine = ++seq
  loading.value = true
  errorMessage.value = null
  try {
    const loaded = await reportApi.weekly(date)
    if (mine === seq) {
      report.value = loaded
    }
  } catch (error) {
    if (mine === seq) {
      errorMessage.value = toApiError(error).message
    }
  } finally {
    if (mine === seq) {
      loading.value = false
    }
  }
}

watch(
  () => route.query.date,
  (date) => load(typeof date === 'string' ? date : undefined),
  { immediate: true },
)

function moveWeek(days: number) {
  if (report.value) {
    router.push({ query: { date: addDays(report.value.weekStart, days) } })
  }
}

function print() {
  window.print()
}

function downloadCsv() {
  if (!report.value) {
    return
  }
  const blob = new Blob([toCsv(report.value)], { type: 'text/csv;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `주간리포트_${report.value.weekStart}.csv`
  link.click()
  URL.revokeObjectURL(link.href)
}

const memoTime = (value: string) => value.slice(5, 16).replace('T', ' ').replace('-', '/')
</script>

<template>
  <section class="weekly">
    <header class="page-head head">
      <div>
        <h1>주간 리포트</h1>
        <p v-if="report" class="period">
          {{ weekLabel(report.weekStart, report.weekEnd) }}
          <span v-if="report.inProgress" class="tag">진행 중 · 오늘까지</span>
        </p>
      </div>
      <div class="tools no-print">
        <button type="button" class="btn" :disabled="loading || !report" @click="moveWeek(-7)">
          이전 주
        </button>
        <button
          type="button"
          class="btn"
          :disabled="loading || !report || !hasNextWeek(report.weekStart, today)"
          @click="moveWeek(7)"
        >
          다음 주
        </button>
        <button type="button" class="btn" :disabled="!report" @click="print">인쇄·PDF</button>
        <button type="button" class="btn" :disabled="!report" @click="downloadCsv">
          CSV 내려받기
        </button>
      </div>
    </header>

    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
    <p v-else-if="!report" class="muted">불러오는 중…</p>

    <template v-else>
      <p class="muted small basis">
        점수 {{ report.startBaseDate ?? '-' }} → {{ report.endBaseDate ?? '-' }} 비교 · 주가
        {{ report.priceDate ?? '-' }} 기준 · 지금 담당 기업 {{ report.summary.companies }}곳
      </p>

      <p v-if="report.summary.companies === 0" class="empty">
        담당 기업이 없어 리포트에 담을 기업이 없어요.
        <RouterLink :to="{ name: 'companies' }">기업 목록</RouterLink>에서 담당 기업을 추가하세요.
      </p>

      <template v-else>
        <section class="section">
          <h2>한눈에</h2>
          <div class="overview">
            <table class="data-table grades">
              <thead>
                <tr>
                  <th scope="col">등급</th>
                  <th scope="col" class="num">주 시작</th>
                  <th scope="col" class="num">주 끝</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="grade in RISK_GRADES" :key="grade">
                  <th scope="row"><GradeBadge :grade="grade" /></th>
                  <td class="num">{{ report.summary.gradesBefore[grade] }}</td>
                  <td
                    class="num"
                    :class="{
                      up: report.summary.gradesAfter[grade] !== report.summary.gradesBefore[grade],
                    }"
                  >
                    {{ report.summary.gradesAfter[grade] }}
                  </td>
                </tr>
                <tr v-if="report.summary.unscoredBefore || report.summary.unscoredAfter">
                  <th scope="row" class="muted">점수 없음</th>
                  <td class="num">{{ report.summary.unscoredBefore }}</td>
                  <td class="num">{{ report.summary.unscoredAfter }}</td>
                </tr>
              </tbody>
            </table>
            <dl class="counts">
              <div>
                <dt>등급 하락</dt>
                <dd :class="{ bad: report.summary.downgraded }">
                  {{ report.summary.downgraded }}곳
                </dd>
              </div>
              <div>
                <dt>등급 상승</dt>
                <dd>{{ report.summary.upgraded }}곳</dd>
              </div>
              <div>
                <dt>위험 공시</dt>
                <dd>{{ report.summary.events }}건</dd>
              </div>
              <div>
                <dt>내 메모</dt>
                <dd>{{ report.summary.memos }}건</dd>
              </div>
            </dl>
          </div>
        </section>

        <section class="section">
          <h2>점수가 바뀐 기업</h2>
          <p v-if="changes.length === 0" class="muted">이번 주 점수가 바뀐 담당 기업이 없어요.</p>
          <ul v-else class="changes">
            <li v-for="change in changes" :key="change.corpCode">
              <div class="change-head">
                <span v-if="change.direction > 0" class="arrow bad" aria-label="등급 하락">▼</span>
                <span v-else-if="change.direction < 0" class="arrow good" aria-label="등급 상승"
                  >▲</span
                >
                <RouterLink
                  :to="{ name: 'company-detail', params: { corpCode: change.corpCode } }"
                  class="corp"
                  >{{ change.corpName }}</RouterLink
                >
                <span class="muted">{{ gradeText(change.before) }}</span>
                <span aria-hidden="true">→</span>
                <GradeBadge :grade="change.after.grade" />
                <strong>{{ change.after.score }}점</strong>
                <span v-if="change.before" class="muted"
                  >({{ signed(change.after.score - change.before.score) }})</span
                >
              </div>
              <ul class="reasons">
                <li v-for="(reason, i) in change.reasons" :key="i">
                  <span class="delta" :class="{ bad: reason.delta > 0 }">{{
                    signed(reason.delta)
                  }}</span>
                  <span>
                    {{ reason.text }}
                    <span class="muted small"
                      >· {{ [...reason.notes, reason.status].join(' · ') }}</span
                    >
                  </span>
                </li>
                <li v-if="change.reasons.length === 0" class="muted small">
                  반영 점수가 바뀐 근거가 없어요 (점수 규칙 변경 등).
                </li>
              </ul>
            </li>
          </ul>
        </section>

        <section class="section">
          <h2>등급 경계에 가까운 기업</h2>
          <p class="muted small">다음 등급까지 5점 이하로 남은 기업이에요.</p>
          <p v-if="report.nearBoundary.length === 0" class="muted">해당하는 기업이 없어요.</p>
          <ul v-else class="plain">
            <li v-for="near in report.nearBoundary" :key="near.corpCode">
              <RouterLink :to="{ name: 'company-detail', params: { corpCode: near.corpCode } }">{{
                near.corpName
              }}</RouterLink>
              {{ RISK_GRADE_LABELS[near.grade] }} {{ near.score }}점 ·
              <strong>{{ RISK_GRADE_LABELS[near.nextGrade] }}까지 {{ near.gap }}점</strong>
            </li>
          </ul>
        </section>

        <section class="section">
          <h2>이번 주 위험 공시</h2>
          <p v-if="report.events.length === 0" class="muted">담당 기업의 위험 공시가 없었어요.</p>
          <div v-else class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th scope="col">공시일</th>
                  <th scope="col">기업</th>
                  <th scope="col">유형</th>
                  <th scope="col">심각도</th>
                  <th scope="col">공시</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in report.events" :key="item.event.rceptNo">
                  <td>{{ shortDate(item.event.disclosedDate) }}</td>
                  <td>{{ item.corpName }}</td>
                  <td>
                    {{ EVENT_TYPE_LABELS[item.event.eventType] }}
                    <span v-if="item.event.status === 'WITHDRAWN'" class="tag">철회</span>
                  </td>
                  <td :class="{ bad: ['CRITICAL', 'HIGH'].includes(item.event.severity) }">
                    {{ SEVERITY_LABELS[item.event.severity] }}
                  </td>
                  <td class="wrap-anywhere">
                    <a
                      :href="dartUrl(item.event.rceptNo)"
                      target="_blank"
                      rel="noopener noreferrer"
                      >{{ item.event.title ?? item.event.rceptNo }}</a
                    >
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="section">
          <h2>새로 공시된 재무·감사의견</h2>
          <p
            v-if="report.financials.length === 0 && report.auditOpinions.length === 0"
            class="muted"
          >
            이번 주 새로 공시된 재무제표나 감사의견이 없어요.
          </p>
          <ul v-else class="plain">
            <li v-for="f in report.financials" :key="`${f.corpCode}-${f.fiscalYear}-${f.quarter}`">
              {{ shortDate(f.disclosedDate) }} {{ f.corpName }} {{ f.fiscalYear }}년
              {{ f.quarter }}분기 · 부채비율
              <template v-if="f.previousDebtRatio != null"
                >{{ formatPercent(f.previousDebtRatio) }} →
              </template>
              <strong>{{ formatPercent(f.debtRatio) }}</strong>
              · 영업이익률 {{ formatPercent(f.operatingMargin) }}
              <template v-if="f.capitalImpairment && f.capitalImpairment !== 'NONE'">
                · <span class="bad">{{ CAPITAL_IMPAIRMENT_LABELS[f.capitalImpairment] }}</span>
              </template>
              <a :href="dartUrl(f.rceptNo)" target="_blank" rel="noopener noreferrer" class="small"
                >원문</a
              >
            </li>
            <li v-for="a in report.auditOpinions" :key="a.audit.rceptNo">
              {{ shortDate(a.audit.disclosedDate) }} {{ a.corpName }} {{ a.audit.fiscalYear }}
              사업연도 감사의견
              <strong :class="{ bad: a.audit.opinion !== 'CLEAN' }">{{
                AUDIT_OPINION_LABELS[a.audit.opinion]
              }}</strong>
              <a
                :href="dartUrl(a.audit.rceptNo)"
                target="_blank"
                rel="noopener noreferrer"
                class="small"
                >원문</a
              >
            </li>
          </ul>
        </section>

        <section class="section">
          <h2>주가</h2>
          <p v-if="report.prices.length === 0" class="muted">주가 정보가 없어요.</p>
          <div v-else class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th scope="col">기업</th>
                  <th scope="col" class="num">종가</th>
                  <th scope="col" class="num">주간</th>
                  <th scope="col" class="num">3개월</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in report.prices" :key="p.corpCode">
                  <td>{{ p.corpName }}</td>
                  <td class="num">
                    {{ p.closePrice.toLocaleString('ko-KR') }}원
                    <span v-if="p.weekChange == null" class="muted small"
                      >({{ shortDate(p.tradeDate) }})</span
                    >
                  </td>
                  <td class="num" :class="{ bad: (p.weekChange ?? 0) <= -10 }">
                    {{ percent(p.weekChange) }}
                  </td>
                  <td class="num" :class="{ bad: (p.threeMonthChange ?? 0) <= -40 }">
                    {{ percent(p.threeMonthChange) }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>

      <section class="section">
        <h2>이번 주 메모</h2>
        <p v-if="report.memos.length === 0" class="muted">이번 주 작성하거나 고친 메모가 없어요.</p>
        <ul v-else class="memos">
          <li v-for="memo in report.memos" :key="memo.id">
            <div class="muted small">{{ memo.corpName }} · {{ memoTime(memo.updatedAt) }}</div>
            <p>{{ memo.content }}</p>
          </li>
        </ul>
      </section>

      <p class="muted small disclaimer">
        여신 관리 참고용 자료이며 투자 권유가 아닙니다. 점수는 규칙 기반이며 근거 공시 원문을 함께
        확인하세요.
      </p>
    </template>
  </section>
</template>

<style scoped>
.weekly {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.head {
  align-items: flex-end;
}

.period {
  margin: var(--space-1) 0 0;
  font-size: 15px;
}

.tools {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.basis,
.empty,
.disclaimer {
  margin: 0;
}

.small {
  font-size: 13px;
}

.tag {
  margin-left: var(--space-1);
  padding: 0 var(--space-1);
  border: 1px solid var(--color-border);
  border-radius: 4px;
  color: var(--color-text-muted);
  font-size: 12px;
  white-space: nowrap;
}

.bad {
  color: var(--color-danger);
}

.good {
  color: var(--grade-normal);
}

.overview {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-8);
}

.grades {
  width: auto;
  min-width: 260px;
}

.up {
  font-weight: 700;
}

.counts {
  display: grid;
  grid-template-columns: repeat(2, minmax(120px, auto));
  gap: var(--space-4) var(--space-8);
  margin: 0;
}

.counts dt {
  color: var(--color-text-muted);
  font-size: 13px;
}

.counts dd {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.changes,
.reasons,
.plain,
.memos {
  margin: 0;
  padding: 0;
  list-style: none;
}

.changes > li {
  padding: var(--space-3) 0;
}

.changes > li + li,
.memos li + li {
  border-top: 1px solid var(--color-border);
}

.change-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.corp {
  font-weight: 700;
}

.arrow {
  font-size: 12px;
}

.reasons {
  margin-top: var(--space-2);
  padding-left: var(--space-6);
}

.reasons li {
  display: flex;
  gap: var(--space-3);
  padding: 2px 0;
}

.delta {
  flex: none;
  width: 36px;
  font-weight: 600;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.plain li {
  padding: var(--space-1) 0;
}

.plain a.small {
  margin-left: var(--space-2);
}

.table-wrap {
  overflow-x: auto;
}

.memos li {
  padding: var(--space-2) 0;
}

.memos p {
  margin: var(--space-1) 0 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

@media print {
  .weekly {
    gap: var(--space-2);
  }

  .section {
    padding: var(--space-3) 0;
    break-inside: avoid;
  }

  a {
    color: inherit;
    text-decoration: none;
  }

  .no-print {
    display: none;
  }
}
</style>
