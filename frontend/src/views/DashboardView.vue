<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'

import { dashboardApi } from '@/api/dashboard'
import { toApiError } from '@/api/http'
import type { Dashboard, RiskGrade } from '@/api/types'
import GradeBadge from '@/components/GradeBadge.vue'
import { EVENT_TYPE_LABELS, RISK_GRADE_LABELS, SEVERITY_LABELS } from '@/constants/labels'
import { useSystemStatusStore } from '@/stores/systemStatus'
import { dayHeading, gradeSegments, groupEventsByDay, monthDay } from '@/views/dashboard'

/** 대시보드 (F210): 담당 기업 등급 분포, 최근 등급 하락, 최근 위험 이벤트 */
const systemStatus = useSystemStatusStore()

const data = ref<Dashboard | null>(null)
const loading = ref(true)
const errorMessage = ref<string | null>(null)

const segments = computed(() => (data.value ? gradeSegments(data.value.portfolio) : []))
const eventDays = computed(() => (data.value ? groupEventsByDay(data.value.riskEvents) : []))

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

function gradeName(grade: RiskGrade | null) {
  return grade ? RISK_GRADE_LABELS[grade] : '산정 전'
}

function detailLink(corpCode: string) {
  return { name: 'company-detail', params: { corpCode } }
}
</script>

<template>
  <section class="dashboard" :aria-busy="loading">
    <div class="page-head">
      <h1>대시보드</h1>
    </div>
    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>

    <template v-else-if="data">
      <section class="dist" aria-labelledby="portfolio-title">
        <div class="section-head">
          <h2 id="portfolio-title">
            {{
              data.portfolio.total > 0
                ? `담당 기업 ${data.portfolio.total}곳의 등급`
                : '담당 기업 등급'
            }}
          </h2>
          <span v-if="data.portfolio.total > 0" class="hint"
            >등급을 누르면 그 등급 기업 목록으로</span
          >
        </div>

        <p v-if="data.portfolio.total === 0" class="empty">
          아직 담당 기업이 없어요.
          <RouterLink :to="{ name: 'companies' }">기업 목록</RouterLink>에서 담당 기업을 추가하면
          등급 분포와 알림을 받을 수 있어요.
        </p>
        <div v-else class="strip">
          <!-- 산정 전은 기업 목록에 맞는 필터가 없어 링크로 만들지 않는다 -->
          <component
            :is="s.grade ? RouterLink : 'span'"
            v-for="s in segments"
            :key="s.grade ?? 'none'"
            :to="s.grade ? companiesLink(s.grade) : undefined"
            class="segment"
            :class="s.grade ? `tone-${s.grade.toLowerCase()}` : 'none'"
            :style="{ flexGrow: s.count }"
            :aria-label="`${gradeName(s.grade)} ${s.count}곳, ${Math.round(s.percent)}%`"
          >
            <strong>{{ s.count }}</strong>
            <span>{{ gradeName(s.grade) }}</span>
          </component>
        </div>
      </section>

      <div class="columns">
        <section aria-labelledby="downgrade-title">
          <h2 id="downgrade-title">최근 7일 등급이 내려간 기업</h2>
          <p class="sub">내 담당 기업을 먼저 보여 줍니다</p>
          <p v-if="data.downgrades.length === 0" class="empty">
            최근 7일 동안 등급이 내려간 기업이 없어요.
          </p>
          <table v-else class="data-table">
            <thead>
              <tr>
                <th scope="col">기업</th>
                <th scope="col">등급 변화</th>
                <th scope="col" class="num">점수</th>
                <th scope="col" class="num">바뀐 날</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="c in data.downgrades" :key="c.corpCode">
                <td>
                  <RouterLink :to="detailLink(c.corpCode)" class="corp">{{
                    c.corpName
                  }}</RouterLink>
                  <span v-if="c.mine" class="mine">담당</span>
                </td>
                <td>
                  <span class="change">
                    <GradeBadge :grade="c.lastGradeChangeFrom" />
                    <svg width="14" height="10" viewBox="0 0 14 10" aria-label="에서">
                      <path
                        d="M1 5h11M8 1l4 4-4 4"
                        fill="none"
                        stroke="currentColor"
                        stroke-width="1.5"
                      />
                    </svg>
                    <GradeBadge :grade="c.grade" />
                  </span>
                </td>
                <td class="num score">{{ c.totalScore ?? '-' }}</td>
                <td class="num">
                  <time :datetime="c.lastGradeChangeDate ?? undefined">{{
                    c.lastGradeChangeDate ? monthDay(c.lastGradeChangeDate) : ''
                  }}</time>
                </td>
              </tr>
            </tbody>
          </table>
        </section>

        <section aria-labelledby="event-title">
          <h2 id="event-title">최근 3일 위험 공시</h2>
          <p class="sub">심각도 높음 이상, 심각한 것부터</p>
          <p v-if="eventDays.length === 0" class="empty">
            최근 3일 동안 공시된 높음 이상 위험 이벤트가 없어요.
          </p>
          <div v-for="day in eventDays" :key="day.date" class="day">
            <h3>
              <time :datetime="day.date">{{ dayHeading(day.date) }}</time>
            </h3>
            <ul>
              <li v-for="e in day.events" :key="e.rceptNo">
                <RouterLink :to="detailLink(e.corpCode)" class="event">
                  <span
                    class="bar"
                    :class="`severity-${e.severity.toLowerCase()}`"
                    aria-hidden="true"
                  ></span>
                  <span class="what">
                    <strong>{{ e.corpName }}</strong>
                    <span v-if="e.mine" class="mine">담당</span>
                    <span class="type">{{ EVENT_TYPE_LABELS[e.eventType] ?? e.eventType }}</span>
                    <span v-if="e.title" class="title">{{ e.title }}</span>
                  </span>
                  <span class="severity">{{ SEVERITY_LABELS[e.severity] }}</span>
                </RouterLink>
              </li>
            </ul>
          </div>
        </section>
      </div>
    </template>
  </section>
</template>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
}

.error-text {
  margin-top: var(--space-6);
}

.section-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.hint,
.sub {
  color: var(--color-text-faint);
  font-size: 13px;
}

.sub {
  margin: 2px 0 var(--space-3);
}

.empty {
  margin: 0;
  padding: var(--space-4) 0;
  border-top: 1px solid var(--color-border);
  color: var(--color-text-muted);
}

/* 등급 분포 띠: 이 화면에서 가장 먼저 보이는 것 */
.dist {
  margin: 22px 0 36px;
}

.strip {
  display: flex;
  gap: 2px;
  height: 56px;
}

.segment {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-width: 52px;
  padding: 8px 12px;
  color: #fff;
  text-decoration: none;
}

.segment:first-child {
  border-radius: var(--radius) 0 0 var(--radius);
}

.segment:last-child {
  border-radius: 0 var(--radius) var(--radius) 0;
}

a.segment:hover {
  filter: brightness(1.08);
}

.segment strong {
  font-size: 20px;
  line-height: 1;
}

.segment span {
  font-size: 12px;
}

.tone-normal {
  background: var(--grade-normal);
}

.tone-watch {
  background: var(--grade-watch);
  color: #2b2208;
}

.tone-caution {
  background: var(--grade-caution);
}

.tone-danger {
  background: var(--grade-danger);
}

.segment.none {
  background: var(--color-subtle);
  color: var(--color-text-muted);
}

.columns {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr);
  gap: 48px;
  align-items: start;
}

.corp {
  color: var(--color-text);
  font-weight: 600;
  text-decoration: none;
}

.corp:hover {
  text-decoration: underline;
}

.mine {
  margin-left: 6px;
  padding: 0 4px;
  border: 1px solid #b9cde4;
  border-radius: 3px;
  color: var(--color-primary);
  font-size: 11px;
  font-weight: 500;
  vertical-align: 1px;
}

.change {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-text-faint);
}

.score {
  font-weight: 600;
}

/* 위험 공시: 날짜로 묶고 왼쪽 색 막대로 심각도 */
.day h3 {
  padding: 14px 0 4px;
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text-faint);
  font-size: 12px;
  font-weight: 500;
}

.day:first-of-type h3 {
  padding-top: 0;
}

.day ul {
  margin: 0;
  padding: 0;
  list-style: none;
}

.event {
  display: grid;
  grid-template-columns: 5px minmax(0, 1fr) auto;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text);
  text-decoration: none;
}

.event:hover strong {
  text-decoration: underline;
}

.bar {
  border-radius: 2px;
}

.severity-critical {
  background: var(--grade-danger);
}

.severity-high {
  background: var(--grade-caution);
}

.severity-medium,
.severity-low {
  background: var(--grade-watch);
}

.what {
  min-width: 0;
}

.type {
  display: block;
  margin-top: 1px;
  color: var(--color-text-muted);
  font-size: 13px;
}

.title {
  display: block;
  overflow: hidden;
  color: var(--color-text-faint);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.severity {
  color: var(--color-text-muted);
  font-size: 12px;
  white-space: nowrap;
}

@media (max-width: 1000px) {
  .columns {
    grid-template-columns: 1fr;
    gap: 36px;
  }
}
</style>
