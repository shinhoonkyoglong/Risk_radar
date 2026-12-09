<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { adminApi, type ReviewDecision, type ReviewItem } from '@/api/admin'
import { toApiError } from '@/api/http'
import { EVENT_TYPE_LABELS, SEVERITY_LABELS } from '@/constants/labels'
import { dartUrl } from '@/views/companyDetail'

/** 확인 필요 이벤트 검수 (F214): 원 공시를 못 찾은 정정 공시, 철회할 이벤트를 못 찾은 철회 공시 */
const PAGE_SIZE = 20

const emit = defineEmits<{ changed: [total: number] }>()

const rows = ref<ReviewItem[]>([])
const total = ref(0)
const page = ref(0)
const loading = ref(true)
const busy = ref<string | null>(null)
const errorMessage = ref<string | null>(null)

const totalPages = computed(() => Math.ceil(total.value / PAGE_SIZE))

async function load(next = page.value) {
  loading.value = true
  errorMessage.value = null
  try {
    const result = await adminApi.needsReview(next, PAGE_SIZE)
    // 마지막 쪽을 다 처리했으면 앞쪽으로
    if (result.content.length === 0 && next > 0) {
      return load(next - 1)
    }
    rows.value = result.content
    total.value = result.totalElements
    page.value = next
    emit('changed', result.totalElements)
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    loading.value = false
  }
}

async function decide(row: ReviewItem, decision: ReviewDecision) {
  const what =
    decision === 'ACTIVATE' ? '새 이벤트로 인정해 점수에 반영' : '이벤트로 보지 않도록 무시'
  if (!window.confirm(`${row.corpName ?? row.corpCode} 공시를 ${what}할까요?`)) {
    return
  }
  busy.value = row.rceptNo
  errorMessage.value = null
  try {
    await adminApi.review(row.rceptNo, decision)
    await load()
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    busy.value = null
  }
}

onMounted(() => load(0))
</script>

<template>
  <section :aria-busy="loading">
    <p class="intro">
      정정 공시인데 원 공시를 못 찾았거나, 철회 공시인데 철회할 이벤트를 못 찾은 경우예요. 처리하기
      전에는 점수에 반영되지 않아요. 결정은 재분류해도 유지됩니다.
    </p>
    <p v-if="errorMessage" class="error-text wrap-anywhere" role="alert">{{ errorMessage }}</p>
    <p v-if="!loading && rows.length === 0 && !errorMessage" class="empty">
      확인할 이벤트가 없어요.
    </p>
    <ul v-else class="rows">
      <li v-for="row in rows" :key="row.rceptNo">
        <div class="info">
          <span class="line">
            <strong>{{ row.corpName ?? row.corpCode }}</strong>
            <span class="kind" :class="row.kind.toLowerCase()">
              {{ row.kind === 'CORRECTION' ? '원 공시 없는 정정' : '대상 없는 철회' }}
            </span>
          </span>
          <span class="meta">
            <time :datetime="row.disclosedDate">{{ row.disclosedDate }}</time>
            <span>{{ EVENT_TYPE_LABELS[row.eventType] ?? row.eventType }}</span>
            <span>심각도 {{ SEVERITY_LABELS[row.severity] }}</span>
          </span>
          <a :href="dartUrl(row.rceptNo)" target="_blank" rel="noopener noreferrer" class="title">
            {{ row.title ?? row.rceptNo }}
          </a>
        </div>
        <div class="buttons">
          <button
            v-if="row.kind === 'CORRECTION'"
            type="button"
            class="btn btn-primary"
            :disabled="busy !== null"
            @click="decide(row, 'ACTIVATE')"
          >
            이벤트로 인정
          </button>
          <button
            type="button"
            class="btn"
            :disabled="busy !== null"
            @click="decide(row, 'DISMISS')"
          >
            무시
          </button>
        </div>
      </li>
    </ul>
    <nav v-if="totalPages > 1" class="pager" aria-label="페이지">
      <button type="button" class="btn" :disabled="page === 0 || loading" @click="load(page - 1)">
        이전
      </button>
      <span class="faint">{{ page + 1 }} / {{ totalPages }}</span>
      <button
        type="button"
        class="btn"
        :disabled="page + 1 >= totalPages || loading"
        @click="load(page + 1)"
      >
        다음
      </button>
    </nav>
  </section>
</template>

<style scoped>
.intro {
  margin: 0 0 var(--space-4);
  color: var(--color-text-muted);
}

.empty {
  margin: 0;
  padding: var(--space-4) 0;
  border-top: 1px solid var(--color-border);
  color: var(--color-text-muted);
}

.faint {
  color: var(--color-text-faint);
}

.rows {
  margin: 0;
  padding: 0;
  border-bottom: 1px solid var(--color-border);
  list-style: none;
}

.rows li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2) var(--space-6);
  padding: 14px 0;
  border-top: 1px solid var(--color-border);
}

.info {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.line {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
}

.line strong {
  font-weight: 600;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0 var(--space-3);
  color: var(--color-text-muted);
  font-size: 13px;
}

.title {
  overflow: hidden;
  color: var(--color-text-faint);
  font-size: 13px;
  text-decoration: none;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.title:hover {
  color: var(--color-primary);
  text-decoration: underline;
}

/* 종류: 테두리만 있는 작은 표시 (색은 등급에만 쓰므로 글자색으로만 구분) */
.kind {
  padding: 0 5px;
  border: 1px solid var(--color-border);
  border-radius: 3px;
  font-size: 11px;
  font-weight: 500;
  line-height: 18px;
}

.kind.correction {
  color: var(--color-primary);
}

.kind.withdrawal {
  color: var(--grade-watch-text);
}

.buttons {
  display: flex;
  gap: var(--space-2);
}

.buttons .btn {
  min-height: 30px;
  padding: 0 var(--space-3);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-4);
}
</style>
