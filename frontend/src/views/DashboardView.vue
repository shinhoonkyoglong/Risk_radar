<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { dashboardApi } from '@/api/dashboard'
import { toApiError } from '@/api/http'
import { RISK_GRADES, type Dashboard, type RiskGrade } from '@/api/types'
import GradeBadge from '@/components/GradeBadge.vue'
import { EVENT_TYPE_LABELS, RISK_GRADE_LABELS, SEVERITY_LABELS } from '@/constants/labels'
import { useSystemStatusStore } from '@/stores/systemStatus'
import { gradeSegments, monthDay } from '@/views/dashboard'

/** 대시보드 (F210): 담당 기업 등급 분포, 최근 등급 하락, 최근 위험 이벤트 */
const systemStatus = useSystemStatusStore()

const data = ref<Dashboard | null>(null)
const loading = ref(true)
const errorMessage = ref<string | null>(null)

const segments = computed(() => (data.value ? gradeSegments(data.value.portfolio) : []))
/** 범례: 위험한 등급부터 */
const legendGrades = [...RISK_GRADES].reverse()

async function load() {
  loading.value = true
  errorMessage.value = null
  try {
    data.value = await dashboardApi.get()
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  load()
  systemStatus.refresh()
})

/** 기업 목록: 내 담당 기업 중 그 등급 */
function companiesLink(grade: RiskGrade) {
  return { name: 'companies', query: { sort: 'SCORE', mine: 'true', grade } }
}

function segmentLabel(grade: RiskGrade | null, count: number, percent: number) {
  return `${grade ? RISK_GRADE_LABELS[grade] : '산정 전'} ${count}곳 (${Math.round(percent)}%)`
}
</script>

<template>
  <section class="dashboard" :aria-busy="loading">
    <h1>대시보드</h1>
    <p v-if="errorMessage" class="card error-text" role="alert">{{ errorMessage }}</p>

    <template v-else-if="data">
      <section class="card" aria-labelledby="portfolio-title">
        <div class="section-head">
          <h2 id="portfolio-title">담당 기업 등급 분포</h2>
          <span class="muted">{{ data.portfolio.total }}곳</span>
        </div>

        <p v-if="data.portfolio.total === 0" class="muted empty">
          아직 담당 기업이 없어요.
          <RouterLink :to="{ name: 'companies' }">기업 목록</RouterLink>에서 담당 기업을 추가하면
          등급 분포와 알림을 받을 수 있어요.
        </p>
        <template v-else>
          <div
            class="bar"
            role="img"
            :aria-label="segments.map((s) => segmentLabel(s.grade, s.count, s.percent)).join(', ')"
          >
            <span
              v-for="s in segments"
              :key="s.grade ?? 'none'"
              class="segment"
              :class="s.grade ? `grade-${s.grade.toLowerCase()}` : 'none'"
              :style="{ flexGrow: s.count }"
              :title="segmentLabel(s.grade, s.count, s.percent)"
            ></span>
          </div>
          <ul class="legend">
            <li v-for="grade in legendGrades" :key="grade">
              <RouterLink :to="companiesLink(grade)">
                <span
                  class="swatch"
                  :class="`grade-${grade.toLowerCase()}`"
                  aria-hidden="true"
                ></span>
                {{ RISK_GRADE_LABELS[grade] }}
                <strong>{{ data.portfolio.grades[grade] }}</strong
                >곳
              </RouterLink>
            </li>
            <!-- 기업 목록에 "점수 없음" 필터가 없으므로 링크로 만들지 않는다 -->
            <li v-if="data.portfolio.unscored > 0" class="unscored">
              <span class="swatch none" aria-hidden="true"></span>
              산정 전 <strong>{{ data.portfolio.unscored }}</strong
              >곳
            </li>
          </ul>
        </template>
      </section>

      <div class="columns">
        <section class="card" aria-labelledby="downgrade-title">
          <div class="section-head">
            <h2 id="downgrade-title">최근 등급 하락</h2>
            <span class="muted">최근 7일 · 담당 기업 먼저</span>
          </div>
          <p v-if="data.downgrades.length === 0" class="muted empty">
            최근 7일 동안 등급이 떨어진 기업이 없어요.
          </p>
          <ul v-else class="rows">
            <li v-for="c in data.downgrades" :key="c.corpCode">
              <RouterLink
                :to="{ name: 'company-detail', params: { corpCode: c.corpCode } }"
                class="row"
              >
                <span class="name">
                  {{ c.corpName }}
                  <span v-if="c.mine" class="tag">담당</span>
                </span>
                <span class="change">
                  <GradeBadge :grade="c.lastGradeChangeFrom" />
                  <span aria-label="에서">→</span>
                  <GradeBadge :grade="c.grade" />
                </span>
                <span class="meta muted">
                  {{ c.totalScore }}점 ·
                  <time :datetime="c.lastGradeChangeDate ?? undefined">
                    {{ c.lastGradeChangeDate ? monthDay(c.lastGradeChangeDate) : '' }}
                  </time>
                </span>
              </RouterLink>
            </li>
          </ul>
        </section>

        <section class="card" aria-labelledby="event-title">
          <div class="section-head">
            <h2 id="event-title">오늘의 위험 이벤트</h2>
            <span class="muted">최근 3일 공시 · 높음 이상</span>
          </div>
          <p v-if="data.riskEvents.length === 0" class="muted empty">
            최근 3일 동안 공시된 높음 이상 위험 이벤트가 없어요.
          </p>
          <ul v-else class="rows">
            <li v-for="e in data.riskEvents" :key="e.rceptNo">
              <RouterLink
                :to="{ name: 'company-detail', params: { corpCode: e.corpCode } }"
                class="row"
              >
                <span class="name">
                  {{ e.corpName }}
                  <span v-if="e.mine" class="tag">담당</span>
                </span>
                <span class="change">
                  <span class="severity" :class="`severity-${e.severity.toLowerCase()}`">
                    {{ SEVERITY_LABELS[e.severity] }}
                  </span>
                  {{ EVENT_TYPE_LABELS[e.eventType] ?? e.eventType }}
                </span>
                <span class="meta muted">
                  <time :datetime="e.disclosedDate">{{ monthDay(e.disclosedDate) }}</time>
                  <template v-if="e.title"> · {{ e.title }}</template>
                </span>
              </RouterLink>
            </li>
          </ul>
        </section>
      </div>
    </template>
  </section>
</template>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

h1,
h2,
.empty {
  margin: 0;
}

h2 {
  font-size: 17px;
}

.section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.section-head .muted {
  font-size: 13px;
}

/* 등급 분포: 한 줄 막대, 조각 사이 2px 틈 */
.bar {
  display: flex;
  gap: 2px;
  height: 20px;
  overflow: hidden;
  border-radius: 4px;
}

.segment {
  min-width: 6px;
}

.grade-normal {
  background: var(--grade-normal);
}

.grade-watch {
  background: var(--grade-watch);
}

.grade-caution {
  background: var(--grade-caution);
}

.grade-danger {
  background: var(--grade-danger);
}

.none {
  background: var(--color-border);
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-6);
  margin: var(--space-3) 0 0;
  padding: 0;
  list-style: none;
}

.legend a {
  color: var(--color-text);
  text-decoration: none;
}

.legend a:hover {
  text-decoration: underline;
}

.legend .unscored {
  color: var(--color-text-muted);
}

.swatch {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: var(--space-1);
  border-radius: 2px;
}

.columns {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(340px, 1fr));
  gap: var(--space-4);
  align-items: start;
}

.rows {
  margin: 0;
  padding: 0;
  list-style: none;
}

.rows li + li {
  border-top: 1px solid var(--color-border);
}

.row {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-3) 0;
  color: var(--color-text);
  text-decoration: none;
}

.row:hover .name {
  text-decoration: underline;
}

.name {
  font-weight: 600;
}

.change {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-1);
  font-size: 14px;
}

.meta {
  grid-column: 1 / -1;
  overflow: hidden;
  font-size: 13px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.tag {
  margin-left: var(--space-1);
  padding: 0 6px;
  border: 1px solid var(--color-primary);
  border-radius: 999px;
  color: var(--color-primary);
  font-size: 12px;
  font-weight: 400;
}

.severity {
  padding: 0 6px;
  border-radius: 4px;
  color: #fff;
  font-size: 12px;
  font-weight: 600;
}

.severity-critical {
  background: var(--grade-danger);
}

.severity-high {
  background: var(--grade-caution);
}

.severity-medium,
.severity-low {
  background: var(--color-text-muted);
}
</style>
