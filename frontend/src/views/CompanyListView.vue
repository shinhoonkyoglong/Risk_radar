<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { companyApi, portfolioApi } from '@/api/company'
import { toApiError } from '@/api/http'
import {
  COMPANY_SORTS,
  INDUSTRY_GROUPS,
  MARKETS,
  RISK_GRADES,
  type CompanyListQuery,
  type CompanySummary,
  type RiskGrade,
} from '@/api/types'
import GradeBadge from '@/components/GradeBadge.vue'
import {
  COMPANY_SORT_LABELS,
  INDUSTRY_GROUP_LABELS,
  MARKET_LABELS,
  RISK_GRADE_LABELS,
} from '@/constants/labels'
import { useAuthStore } from '@/stores/auth'
import { fromRouteQuery, toRouteQuery } from './companyListQuery'

// 기업 목록 (F101·F102). 조건은 주소창 쿼리에 두어 상세에 갔다 와도 유지한다
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const query = computed(() => fromRouteQuery(route.query, auth.member?.industryGroups ?? []))
const keyword = ref(query.value.keyword)
const showIndustries = ref(false)

const rows = ref<CompanySummary[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref<string | null>(null)
const notice = ref<string | null>(null)
const busy = ref(new Set<string>())

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / query.value.size)))
const usingMemberDefault = computed(() => Object.keys(route.query).length === 0)
const industrySummary = computed(() => {
  const selected = query.value.industryGroup
  if (selected.length === 0) {
    return '전체 업종'
  }
  const names = selected.map((g) => INDUSTRY_GROUP_LABELS[g])
  return names.length <= 2
    ? names.join(', ')
    : `${names.slice(0, 2).join(', ')} 외 ${names.length - 2}개`
})

/** 조건을 바꾸면 첫 페이지부터 (페이지 이동만 page를 넘긴다) */
function update(change: Partial<CompanyListQuery>) {
  const next = { ...query.value, page: 0, ...change }
  router.replace({ query: toRouteQuery(next) })
}

function toggle<T>(list: T[], value: T): T[] {
  return list.includes(value) ? list.filter((v) => v !== value) : [...list, value]
}

function search() {
  update({ keyword: keyword.value })
}

function resetFilters() {
  keyword.value = ''
  update({ industryGroup: [], grade: [], market: [], mine: false, keyword: '' })
}

let requestSeq = 0
async function load(current: CompanyListQuery) {
  const seq = ++requestSeq
  loading.value = true
  errorMessage.value = null
  try {
    const page = await companyApi.list(current)
    if (seq !== requestSeq) {
      return // 더 늦게 보낸 요청의 결과만 쓴다
    }
    rows.value = page.content
    total.value = page.totalElements
  } catch (error) {
    if (seq === requestSeq) {
      errorMessage.value = toApiError(error).message
      rows.value = []
      total.value = 0
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

watch(
  query,
  (current) => {
    keyword.value = current.keyword
    load(current)
  },
  { immediate: true },
)

async function toggleMine(row: CompanySummary) {
  notice.value = null
  busy.value.add(row.corpCode)
  try {
    if (row.mine) {
      await portfolioApi.remove(row.corpCode)
    } else {
      await portfolioApi.add(row.corpCode)
    }
    row.mine = !row.mine
    if (query.value.mine && !row.mine) {
      load(query.value) // "담당 기업만"에서 해제하면 목록에서 빠진다
    }
  } catch (error) {
    notice.value = toApiError(error).message
  } finally {
    busy.value.delete(row.corpCode)
  }
}

/** 등급 변동 방향: RISK_GRADES는 좋은 순서 */
function direction(row: CompanySummary): 'up' | 'down' | null {
  if (!row.grade || !row.lastGradeChangeFrom) {
    return null
  }
  const order = (g: RiskGrade) => RISK_GRADES.indexOf(g)
  return order(row.grade) > order(row.lastGradeChangeFrom) ? 'down' : 'up'
}
</script>

<template>
  <section class="company-list">
    <div class="page-head">
      <h1>
        기업 목록 <span class="count">{{ total.toLocaleString() }}곳</span>
      </h1>
    </div>

    <div class="filters">
      <form class="search" role="search" @submit.prevent="search">
        <input
          v-model="keyword"
          type="search"
          maxlength="50"
          placeholder="기업명 또는 종목코드"
          aria-label="기업명 또는 종목코드 검색"
        />
        <button type="submit" class="btn btn-primary">검색</button>
      </form>

      <div class="row">
        <span class="label">업종</span>
        <button
          type="button"
          class="chip"
          :aria-expanded="showIndustries"
          @click="showIndustries = !showIndustries"
        >
          {{ industrySummary }} ▾
        </button>
        <span v-if="usingMemberDefault && query.industryGroup.length" class="muted hint">
          내 담당 업종으로 시작했어요
        </span>
      </div>
      <div v-if="showIndustries" class="industries" role="group" aria-label="업종">
        <label v-for="group in INDUSTRY_GROUPS" :key="group" class="option">
          <input
            type="checkbox"
            :checked="query.industryGroup.includes(group)"
            @change="update({ industryGroup: toggle(query.industryGroup, group) })"
          />
          {{ INDUSTRY_GROUP_LABELS[group] }}
        </label>
        <button type="button" class="link" @click="update({ industryGroup: [] })">전체 업종</button>
      </div>

      <div class="row" role="group" aria-label="리스크 등급">
        <span class="label">등급</span>
        <button
          v-for="grade in RISK_GRADES"
          :key="grade"
          type="button"
          class="chip"
          :class="{ on: query.grade.includes(grade) }"
          :aria-pressed="query.grade.includes(grade)"
          @click="update({ grade: toggle(query.grade, grade) })"
        >
          {{ RISK_GRADE_LABELS[grade] }}
        </button>
      </div>

      <div class="row" role="group" aria-label="시장">
        <span class="label">시장</span>
        <button
          v-for="market in MARKETS"
          :key="market"
          type="button"
          class="chip"
          :class="{ on: query.market.includes(market) }"
          :aria-pressed="query.market.includes(market)"
          @click="update({ market: toggle(query.market, market) })"
        >
          {{ MARKET_LABELS[market] }}
        </button>
        <label class="mine">
          <input type="checkbox" :checked="query.mine" @change="update({ mine: !query.mine })" />
          담당 기업만
        </label>
      </div>

      <div class="row end">
        <button type="button" class="link" @click="resetFilters">조건 초기화</button>
        <label class="sort">
          정렬
          <select
            :value="query.sort"
            @change="
              update({
                sort: ($event.target as HTMLSelectElement).value as CompanyListQuery['sort'],
              })
            "
          >
            <option v-for="sort in COMPANY_SORTS" :key="sort" :value="sort">
              {{ COMPANY_SORT_LABELS[sort] }}
            </option>
          </select>
        </label>
      </div>
    </div>

    <p v-if="notice" class="error-text" role="alert">{{ notice }}</p>

    <div class="results" :aria-busy="loading">
      <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
      <p v-else-if="!loading && rows.length === 0" class="empty muted">
        조건에 맞는 기업이 없어요.
      </p>
      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col" class="star-col"><span class="sr-only">담당</span></th>
              <th scope="col">기업</th>
              <th scope="col">시장</th>
              <th scope="col">업종</th>
              <th scope="col">등급</th>
              <th scope="col" class="num">점수</th>
              <th scope="col">등급 변동</th>
            </tr>
          </thead>
          <tbody :class="{ dim: loading }">
            <tr v-for="row in rows" :key="row.corpCode">
              <td class="star-col">
                <button
                  type="button"
                  class="star"
                  :class="{ on: row.mine }"
                  :disabled="busy.has(row.corpCode)"
                  :aria-pressed="row.mine"
                  :aria-label="row.mine ? `${row.corpName} 담당 해제` : `${row.corpName} 담당 추가`"
                  :title="row.mine ? '담당 해제' : '담당 추가'"
                  @click="toggleMine(row)"
                >
                  {{ row.mine ? '★' : '☆' }}
                </button>
              </td>
              <td>
                <RouterLink
                  :to="{ name: 'company-detail', params: { corpCode: row.corpCode } }"
                  class="name"
                >
                  {{ row.corpName }}
                </RouterLink>
                <span class="muted code">{{ row.stockCode }}</span>
                <span v-if="row.listingStatus === 'DELISTED'" class="delisted">상장폐지</span>
              </td>
              <td>{{ MARKET_LABELS[row.market] }}</td>
              <td>{{ row.industryGroup ? INDUSTRY_GROUP_LABELS[row.industryGroup] : '-' }}</td>
              <td><GradeBadge :grade="row.grade" /></td>
              <td class="num">{{ row.totalScore ?? '-' }}</td>
              <td class="change">
                <template v-if="row.lastGradeChangeDate && row.lastGradeChangeFrom">
                  <span class="dir" :class="direction(row)">{{
                    direction(row) === 'down' ? '하락' : '상향'
                  }}</span>
                  <GradeBadge :grade="row.lastGradeChangeFrom" />
                  <span class="arrow" aria-label="에서">→</span>
                  <GradeBadge :grade="row.grade" />
                  <time class="date" :datetime="row.lastGradeChangeDate">{{
                    row.lastGradeChangeDate
                  }}</time>
                </template>
                <span v-else class="muted">-</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <nav v-if="totalPages > 1" class="pager" aria-label="페이지">
        <button
          type="button"
          class="btn"
          :disabled="query.page === 0 || loading"
          @click="update({ page: query.page - 1 })"
        >
          이전
        </button>
        <span class="muted">{{ query.page + 1 }} / {{ totalPages }}</span>
        <button
          type="button"
          class="btn"
          :disabled="query.page + 1 >= totalPages || loading"
          @click="update({ page: query.page + 1 })"
        >
          다음
        </button>
      </nav>
    </div>
  </section>
</template>

<style scoped>
.company-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.count {
  margin-left: var(--space-1);
  color: var(--color-text-faint);
  font-size: 15px;
  font-weight: 400;
  letter-spacing: 0;
}

/* 조건: 제목 줄 아래 연한 바탕 한 칸 */
.filters {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  border-radius: var(--radius);
  background: var(--color-subtle);
}

.search {
  display: flex;
  gap: var(--space-2);
}

.search input {
  flex: 1;
  min-width: 0;
  max-width: 360px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
}

.row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.row.end {
  justify-content: space-between;
}

.label {
  width: 40px;
  color: var(--color-text-muted);
}

.hint {
  font-size: 13px;
}

.chip {
  min-height: 30px;
  padding: 0 var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
  color: var(--color-text);
}

.chip:hover:not(.on) {
  border-color: var(--color-text-faint);
}

.chip.on {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: #fff;
}

.industries {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: var(--space-2);
  padding-left: 48px;
}

.option,
.mine {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.mine {
  margin-left: var(--space-4);
}

.link {
  padding: 0;
  border: none;
  background: none;
  color: var(--color-primary);
  text-align: left;
}

.sort {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.sort select {
  padding: var(--space-1) var(--space-2);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
}

.results {
  margin-top: var(--space-2);
}

.empty {
  margin: 0;
  padding: var(--space-6) 0;
  border-top: 1px solid var(--color-border);
}

.table-wrap {
  overflow-x: auto;
}

table {
  white-space: nowrap;
}

.data-table td {
  padding-top: 9px;
  padding-bottom: 9px;
}

.data-table th:not(.num),
.data-table td:not(.num) {
  padding-right: var(--space-4);
}

.data-table .num {
  padding-right: var(--space-6);
}

tbody.dim {
  opacity: 0.5;
}

.data-table .star-col {
  width: 32px;
  padding-right: 0;
}

.star {
  padding: 0;
  border: none;
  background: none;
  color: var(--color-text-muted);
  font-size: 18px;
  line-height: 1;
}

.star.on {
  color: var(--grade-watch);
}

.name {
  color: var(--color-text);
  font-weight: 600;
  text-decoration: none;
}

.name:hover {
  text-decoration: underline;
}

.code,
.date {
  margin-left: var(--space-2);
  color: var(--color-text-faint);
  font-size: 13px;
}

.delisted {
  margin-left: var(--space-2);
  padding: 0 var(--space-1);
  border: 1px solid var(--color-danger);
  border-radius: 4px;
  color: var(--color-danger);
  font-size: 12px;
}

.change {
  display: flex;
  align-items: center;
  gap: 6px;
}

.dir {
  min-width: 28px;
  font-size: 12px;
  font-weight: 600;
}

.dir.down {
  color: var(--color-danger);
}

.dir.up {
  color: var(--grade-normal);
}

.arrow {
  color: var(--color-text-faint);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  padding: var(--space-3);
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
}
</style>
