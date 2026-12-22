<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { companyApi, portfolioApi } from '@/api/company'
import { toApiError } from '@/api/http'
import type { CompanyDetail, CompanyTrend } from '@/api/types'
import AiSummarySection from '@/components/AiSummarySection.vue'
import GradeBadge from '@/components/GradeBadge.vue'
import MemoSection from '@/components/MemoSection.vue'
import TrendChart from '@/components/TrendChart.vue'
import {
  AUDIT_OPINION_LABELS,
  CAPITAL_IMPAIRMENT_LABELS,
  EVENT_TYPE_LABELS,
  INDUSTRY_GROUP_LABELS,
  MARKET_LABELS,
  RISK_GRADE_LABELS,
  SEVERITY_LABELS,
} from '@/constants/labels'
import {
  dartUrl,
  describeReason,
  formatChange,
  formatEok,
  formatPercent,
  groupEvents,
  NO_VALUE,
} from './companyDetail'

// 기업 상세 (F209)
const props = defineProps<{
  /** DART 고유번호 (8자리 문자열) */
  corpCode: string
}>()

const PERIODS = [
  { months: 3, label: '3개월' },
  { months: 12, label: '1년' },
  { months: 36, label: '3년' },
  { months: 84, label: '7년' },
]

const detail = ref<CompanyDetail | null>(null)
const errorMessage = ref<string | null>(null)
const trend = ref<CompanyTrend | null>(null)
const trendError = ref<string | null>(null)
const months = ref(12)
const notice = ref<string | null>(null)
const saving = ref(false)

// 목록에서 왔으면 그때의 검색 조건으로 돌아간다
const previous: unknown = window.history.state?.back
const listLink =
  typeof previous === 'string' && /^\/companies(\?|$)/.test(previous)
    ? previous
    : { name: 'companies' }

const company = computed(() => detail.value?.company ?? null)
const reasons = computed(() =>
  (detail.value?.reasons ?? []).map((reason) => ({
    ...reason,
    ...describeReason(reason, detail.value?.auditOpinions ?? []),
  })),
)
const noReasonText = computed(() => {
  const score = company.value?.totalScore
  if (score == null) {
    return '아직 점수를 계산하지 않았어요.'
  }
  return score > 0 ? '이 점수의 근거가 저장돼 있지 않아요.' : '점수에 반영된 위험 신호가 없어요.'
})
const eventGroups = computed(() => groupEvents(detail.value?.events ?? []))
/** 차트는 오래된 분기부터 */
const quarters = computed(() => [...(detail.value?.financials ?? [])].reverse())
const quarterLabels = computed(() =>
  quarters.value.map((f) => `${String(f.fiscalYear).slice(2)}.${f.quarter}Q`),
)

watch(
  () => props.corpCode,
  async (corpCode) => {
    detail.value = null
    errorMessage.value = null
    notice.value = null
    try {
      const loaded = await companyApi.detail(corpCode)
      if (corpCode === props.corpCode) {
        detail.value = loaded
      }
    } catch (error) {
      if (corpCode === props.corpCode) {
        errorMessage.value = toApiError(error).message
      }
    }
  },
  { immediate: true },
)

let trendSeq = 0
watch(
  [() => props.corpCode, months],
  async ([corpCode, period], [previousCorp]) => {
    const seq = ++trendSeq
    trendError.value = null
    if (corpCode !== previousCorp) {
      trend.value = null
    }
    try {
      const loaded = await companyApi.trend(corpCode, period)
      if (seq === trendSeq) {
        trend.value = loaded
      }
    } catch (error) {
      if (seq === trendSeq) {
        trendError.value = toApiError(error).message
      }
    }
  },
  { immediate: true },
)

async function toggleMine() {
  const target = company.value
  if (!target) {
    return
  }
  notice.value = null
  saving.value = true
  try {
    await (target.mine ? portfolioApi.remove(target.corpCode) : portfolioApi.add(target.corpCode))
    target.mine = !target.mine
  } catch (error) {
    notice.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}

const points = (value: number) => `${value}점`
const won = (value: number) => `${value.toLocaleString('ko-KR')}원`
</script>

<template>
  <section class="company-detail">
    <RouterLink :to="listLink" class="back">← 기업 목록</RouterLink>

    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
    <p v-else-if="!detail || !company" class="muted">불러오는 중…</p>

    <template v-else>
      <header class="page-head head">
        <div>
          <h1>
            {{ company.corpName }}
            <span class="muted code">{{ company.stockCode }}</span>
            <span v-if="company.listingStatus === 'DELISTED'" class="tag danger">
              상장폐지 {{ company.delistedDate }}
            </span>
          </h1>
          <p class="muted sub">
            <span>{{ MARKET_LABELS[company.market] }}</span>
            <span>{{
              company.industryGroup ? INDUSTRY_GROUP_LABELS[company.industryGroup] : '업종 미정'
            }}</span>
            <span v-if="company.industryName">{{ company.industryName }}</span>
          </p>
        </div>
        <div class="score">
          <GradeBadge :grade="company.grade" solid />
          <strong v-if="company.totalScore != null">{{ company.totalScore }}점</strong>
          <span v-if="company.baseDate" class="muted small">{{ company.baseDate }} 기준</span>
        </div>
        <button
          type="button"
          class="btn"
          :class="{ 'btn-primary': !company.mine }"
          :disabled="saving"
          @click="toggleMine"
        >
          {{ company.mine ? '★ 담당 해제' : '☆ 담당 추가' }}
        </button>
      </header>
      <p v-if="notice" class="error-text" role="alert">{{ notice }}</p>

      <AiSummarySection :corp-code="company.corpCode" :base-date="company.baseDate" />

      <section class="section">
        <h2>점수 근거</h2>
        <p v-if="reasons.length === 0" class="muted">
          {{ noReasonText }}
        </p>
        <ul v-else class="reasons">
          <li v-for="(reason, i) in reasons" :key="i" :class="{ off: !reason.applied }">
            <span class="plus">+{{ reason.score }}</span>
            <span>
              {{ reason.text }}
              <span v-for="note in reason.notes" :key="note" class="muted small">· {{ note }}</span>
              <span v-if="!reason.applied" class="small">· 같은 위험으로 중복 반영 안 됨</span>
              <a
                v-if="reason.refRceptNo"
                :href="dartUrl(reason.refRceptNo)"
                target="_blank"
                rel="noopener noreferrer"
                class="small source"
                >원문</a
              >
            </span>
          </li>
        </ul>
      </section>

      <section class="section">
        <div class="section-head">
          <h2>점수·주가 추이</h2>
          <div class="periods" role="group" aria-label="기간">
            <button
              v-for="period in PERIODS"
              :key="period.months"
              type="button"
              class="chip"
              :class="{ on: months === period.months }"
              :aria-pressed="months === period.months"
              @click="months = period.months"
            >
              {{ period.label }}
            </button>
          </div>
        </div>
        <p v-if="trendError" class="error-text" role="alert">{{ trendError }}</p>
        <div v-else-if="trend" class="charts">
          <div>
            <h3>리스크 점수</h3>
            <TrendChart
              v-if="trend.scores.length"
              label="리스크 점수 추이"
              :labels="trend.scores.map((s) => s.date)"
              :values="trend.scores.map((s) => s.score)"
              :format="points"
              :note="(i) => (trend?.scores[i] ? RISK_GRADE_LABELS[trend.scores[i].grade] : '')"
              from-zero
              :step="20"
            />
            <p v-else class="muted">이 기간의 점수가 없어요.</p>
          </div>
          <div>
            <h3>종가</h3>
            <TrendChart
              v-if="trend.prices.length"
              label="종가 추이"
              :labels="trend.prices.map((p) => p.date)"
              :values="trend.prices.map((p) => p.closePrice)"
              :format="won"
            />
            <p v-else class="muted">이 기간의 주가가 없어요.</p>
          </div>
        </div>
      </section>

      <section class="section">
        <h2>재무</h2>
        <p v-if="quarters.length === 0" class="muted">수집된 재무 정보가 없어요.</p>
        <template v-else>
          <div class="charts">
            <div>
              <h3>부채비율</h3>
              <TrendChart
                label="부채비율 추이"
                :labels="quarterLabels"
                :values="quarters.map((f) => f.debtRatio)"
                :format="formatPercent"
                from-zero
              />
            </div>
            <div>
              <h3>영업이익률</h3>
              <TrendChart
                label="영업이익률 추이"
                :labels="quarterLabels"
                :values="quarters.map((f) => f.operatingMargin)"
                :format="formatPercent"
                from-zero
              />
            </div>
          </div>
          <div class="table-wrap">
            <table>
              <caption class="muted small">
                금액 단위: 억원 · 손익은 분기 3개월 값 · 괄호는 전년 같은 분기 대비
              </caption>
              <thead>
                <tr>
                  <th scope="col">분기</th>
                  <th scope="col">구분</th>
                  <th scope="col" class="num">매출</th>
                  <th scope="col" class="num">영업이익</th>
                  <th scope="col" class="num">순이익</th>
                  <th scope="col" class="num">영업이익률</th>
                  <th scope="col" class="num">부채비율</th>
                  <th scope="col">자본잠식</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="f in detail.financials" :key="`${f.fiscalYear}-${f.quarter}`">
                  <th scope="row">{{ f.fiscalYear }}년 {{ f.quarter }}분기</th>
                  <td>{{ f.fsDiv === 'OFS' ? '별도' : '연결' }}</td>
                  <td class="num">
                    {{ formatEok(f.revenue) }}
                    <span v-if="f.revenueYoy != null" class="muted small">
                      ({{ formatChange(f.revenueYoy) }})
                    </span>
                  </td>
                  <td class="num">
                    {{ formatEok(f.operatingIncome) }}
                    <span v-if="f.operatingIncomeYoy != null" class="muted small">
                      ({{ formatChange(f.operatingIncomeYoy) }})
                    </span>
                  </td>
                  <td class="num">{{ formatEok(f.netIncome) }}</td>
                  <td class="num">{{ formatPercent(f.operatingMargin) }}</td>
                  <td class="num">{{ formatPercent(f.debtRatio) }}</td>
                  <td>
                    {{
                      f.capitalImpairment
                        ? CAPITAL_IMPAIRMENT_LABELS[f.capitalImpairment]
                        : NO_VALUE
                    }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <template v-if="detail.auditOpinions.length">
          <h3>감사의견</h3>
          <ul class="audits">
            <li v-for="audit in detail.auditOpinions" :key="audit.fiscalYear">
              {{ audit.fiscalYear }}년
              <a
                :href="dartUrl(audit.rceptNo)"
                target="_blank"
                rel="noopener noreferrer"
                :class="{ bad: audit.opinion !== 'CLEAN' }"
                >{{ AUDIT_OPINION_LABELS[audit.opinion] }}</a
              >
            </li>
          </ul>
        </template>
      </section>

      <section class="section">
        <h2>위험 이벤트</h2>
        <p v-if="eventGroups.length === 0" class="muted">위험 이벤트로 분류된 공시가 없어요.</p>
        <ol v-else class="timeline">
          <li
            v-for="group in eventGroups"
            :key="group.key"
            :class="{ off: group.first.status === 'WITHDRAWN' }"
          >
            <time :datetime="group.first.eventDate">{{ group.first.eventDate }}</time>
            <div>
              <strong>{{ EVENT_TYPE_LABELS[group.first.eventType] }}</strong>
              <span class="tag" :class="{ danger: ['CRITICAL', 'HIGH'].includes(group.severity) }">
                심각도 {{ SEVERITY_LABELS[group.severity] }}
              </span>
              <span v-if="group.first.status === 'WITHDRAWN'" class="tag">
                철회 {{ group.first.statusEffectiveDate }}
              </span>
              <a
                v-for="event in group.events"
                :key="event.rceptNo"
                :href="dartUrl(event.rceptNo)"
                target="_blank"
                rel="noopener noreferrer"
                class="disclosure small"
                >{{ event.title }}</a
              >
            </div>
          </li>
        </ol>
      </section>

      <MemoSection :corp-code="company.corpCode" />
    </template>
  </section>
</template>

<style scoped>
.company-detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.back {
  align-self: flex-start;
  text-decoration: none;
}

.head {
  align-items: center;
  gap: var(--space-4);
}

.sub {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-3);
}

.head > :first-child {
  flex: 1;
  min-width: 240px;
}

.sub {
  margin: var(--space-1) 0 0;
}

.code {
  font-size: 15px;
  font-weight: 400;
}

.small {
  font-size: 13px;
}

.score {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.score strong {
  font-size: 22px;
}

h3 {
  margin-bottom: var(--space-2);
  color: var(--color-text-muted);
  font-size: 14px;
}

.tag {
  margin-left: var(--space-1);
  padding: 0 var(--space-1);
  border: 1px solid var(--color-border);
  border-radius: 4px;
  color: var(--color-text-muted);
  font-size: 12px;
  font-weight: 400;
  white-space: nowrap;
}

.tag.danger {
  border-color: var(--color-danger);
  color: var(--color-danger);
}

.reasons,
.timeline,
.audits {
  margin: 0;
  padding: 0;
  list-style: none;
}

.reasons li {
  display: flex;
  gap: var(--space-3);
  padding: var(--space-2) 0;
}

.reasons li + li,
.timeline li + li {
  border-top: 1px solid var(--color-border);
}

.plus {
  flex: none;
  width: 40px;
  font-weight: 600;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.off,
.off .plus,
.off strong {
  color: var(--color-text-muted);
  font-weight: 400;
}

.off strong {
  text-decoration: line-through;
}

.source {
  margin-left: var(--space-2);
}

.section-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-2);
}

.periods {
  display: flex;
  gap: var(--space-1);
  margin-bottom: var(--space-3);
}

.chip {
  min-height: 30px;
  padding: 0 var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
  color: var(--color-text);
}

.chip.on {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: #fff;
}

.charts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 360px), 1fr));
  gap: var(--space-6);
}

/* 캔버스가 칸보다 넓어지지 않게 */
.charts > * {
  min-width: 0;
}

.table-wrap {
  margin: var(--space-4) 0;
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  white-space: nowrap;
}

caption {
  padding-bottom: var(--space-2);
  text-align: left;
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

tbody th {
  font-weight: 400;
}

.num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.audits {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
}

.bad {
  color: var(--color-danger);
  font-weight: 600;
}

.timeline li {
  display: flex;
  gap: var(--space-4);
  padding: var(--space-3) 0;
}

.timeline time {
  flex: none;
  color: var(--color-text-muted);
  font-variant-numeric: tabular-nums;
}

.disclosure {
  display: block;
  margin-top: var(--space-1);
}
</style>
