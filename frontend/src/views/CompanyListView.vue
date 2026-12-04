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
    <header class="title">
      <h1>기업 목록</h1>
      <span class="muted">{{ total.toLocaleString() }}곳</span>
    </header>

    <div class="card filters">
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

    <div class="card table-card" :aria-busy="loading">
      <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
      <p v-else-if="!loading && rows.length === 0" class="empty muted">
        조건에 맞는 기업이 없어요.
      </p>
      <div v-else class="table-wrap">
        <table>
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
                  <span :class="direction(row)">
                    {{ direction(row) === 'down' ? '▼' : '▲' }}
                    {{ RISK_GRADE_LABELS[row.lastGradeChangeFrom] }} →
                    {{ row.grade ? RISK_GRADE_LABELS[row.grade] : '-' }}
                  </span>
                  <span class="muted date">{{ row.lastGradeChangeDate }}</span>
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

.title {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
}

.filters {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
}

.search {
  display: flex;
  gap: var(--space-2);
}

.search input {
  flex: 1;
  max-width: 360px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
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
  padding: var(--space-1) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: 999px;
  background: var(--color-surface);
  color: var(--color-text);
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
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  background: var(--color-surface);
}

.table-card {
  padding: 0;
}

.table-card > .error-text,
.empty {
  padding: var(--space-6);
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

th {
  color: var(--color-text-muted);
  font-size: 13px;
  font-weight: 600;
}

tbody.dim {
  opacity: 0.5;
}

.num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.star-col {
  width: 40px;
  text-align: center;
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
  font-weight: 600;
  text-decoration: none;
}

.code,
.date {
  margin-left: var(--space-2);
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

.change .down {
  color: var(--color-danger);
}

.change .up {
  color: var(--grade-normal);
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
