<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { portfolioApi } from '@/api/company'
import { toApiError } from '@/api/http'
import type { CompanySummary } from '@/api/types'
import GradeBadge from '@/components/GradeBadge.vue'
import { INDUSTRY_GROUP_LABELS } from '@/constants/labels'

/** 백엔드 PortfolioService.MAX_COMPANIES */
const MAX_COMPANIES = 50

/** 담당 기업 (F104). 해제한 기업은 화면을 떠날 때까지 남겨 두어 바로 되돌릴 수 있다 */
const rows = ref<CompanySummary[] | null>(null)
const errorMessage = ref<string | null>(null)
const busy = ref(new Set<string>())

const count = computed(() => rows.value?.filter((row) => row.mine).length ?? 0)

onMounted(async () => {
  try {
    rows.value = await portfolioApi.list()
  } catch (error) {
    errorMessage.value = toApiError(error).message
  }
})

async function toggle(row: CompanySummary) {
  errorMessage.value = null
  busy.value.add(row.corpCode)
  try {
    await (row.mine ? portfolioApi.remove(row.corpCode) : portfolioApi.add(row.corpCode))
    row.mine = !row.mine
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    busy.value.delete(row.corpCode)
  }
}
</script>

<template>
  <section class="section">
    <h2>
      담당 기업 <span v-if="rows" class="muted count">{{ count }} / {{ MAX_COMPANIES }}곳</span>
    </h2>
    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
    <p v-if="rows?.length === 0" class="muted">
      아직 담당 기업이 없어요.
      <RouterLink :to="{ name: 'companies' }">기업 목록</RouterLink>에서 ★을 눌러 추가하세요.
    </p>
    <div v-else-if="rows" class="table-wrap">
      <table>
        <thead>
          <tr>
            <th scope="col">기업</th>
            <th scope="col">업종</th>
            <th scope="col">등급</th>
            <th scope="col" class="num">점수</th>
            <th scope="col"><span class="sr-only">담당 해제</span></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.corpCode" :class="{ off: !row.mine }">
            <td>
              <RouterLink :to="{ name: 'company-detail', params: { corpCode: row.corpCode } }">
                {{ row.corpName }}
              </RouterLink>
              <span v-if="row.listingStatus === 'DELISTED'" class="delisted">상장폐지</span>
            </td>
            <td>{{ row.industryGroup ? INDUSTRY_GROUP_LABELS[row.industryGroup] : '-' }}</td>
            <td><GradeBadge :grade="row.grade" /></td>
            <td class="num">{{ row.totalScore ?? '-' }}</td>
            <td class="num">
              <button
                type="button"
                class="btn"
                :disabled="busy.has(row.corpCode)"
                :aria-label="`${row.corpName} ${row.mine ? '해제' : '다시 추가'}`"
                @click="toggle(row)"
              >
                {{ row.mine ? '해제' : '다시 추가' }}
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.section {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

p {
  margin: 0;
}

.count {
  font-size: 14px;
  font-weight: 400;
}

.table-wrap {
  position: relative; /* sr-only 글자가 스크롤 영역 밖으로 나가지 않게 */
  align-self: stretch;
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
}

.num {
  text-align: right;
}

.off td:not(:last-child) {
  opacity: 0.5;
}

.delisted {
  margin-left: var(--space-2);
  color: var(--color-danger);
  font-size: 12px;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
}
</style>
