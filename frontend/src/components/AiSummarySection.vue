<script setup lang="ts">
import { ref, watch } from 'vue'

import { aiSummaryApi } from '@/api/aiSummary'
import { toApiError } from '@/api/http'
import type { AiSummary } from '@/api/types'
import { dartUrl } from '@/views/companyDetail'

/**
 * 기업 상세의 AI 리스크 요약 (F217). 비용이 드는 호출이라 버튼을 눌러야 만든다.
 * 같은 점수 기준일 요약이 있으면 화면을 열 때 바로 보인다.
 */
const props = defineProps<{ corpCode: string; baseDate: string | null }>()

const summary = ref<AiSummary | null>(null)
const loading = ref(false)
const creating = ref(false)
const errorMessage = ref<string | null>(null)

/** "2026-12-09T14:05:00+09:00" → "2026-12-09 14:05" */
function when(value: string) {
  return value.slice(0, 16).replace('T', ' ')
}

let seq = 0
watch(
  () => [props.corpCode, props.baseDate] as const,
  async ([corpCode, baseDate]) => {
    const current = ++seq
    summary.value = null
    errorMessage.value = null
    if (!baseDate) {
      return
    }
    loading.value = true
    try {
      const found = await aiSummaryApi.find(corpCode)
      if (current === seq) {
        summary.value = found
      }
    } catch (error) {
      if (current === seq) {
        errorMessage.value = toApiError(error).message
      }
    } finally {
      if (current === seq) {
        loading.value = false
      }
    }
  },
  { immediate: true },
)

async function create() {
  const current = seq
  creating.value = true
  errorMessage.value = null
  try {
    const created = await aiSummaryApi.create(props.corpCode)
    if (current === seq) {
      summary.value = created
    }
  } catch (error) {
    if (current === seq) {
      errorMessage.value = toApiError(error).message
    }
  } finally {
    creating.value = false
  }
}
</script>

<template>
  <section class="section ai-summary" aria-labelledby="ai-summary-title">
    <div class="head">
      <h2 id="ai-summary-title">AI 요약</h2>
      <button
        v-if="baseDate && !summary && !loading"
        type="button"
        class="btn btn-primary"
        :disabled="creating"
        @click="create"
      >
        {{ creating ? '요약하는 중…' : '요약 만들기' }}
      </button>
    </div>

    <p v-if="!baseDate" class="muted">점수를 계산한 뒤에 요약할 수 있어요.</p>
    <p v-else-if="loading" class="muted">불러오는 중…</p>
    <p v-else-if="!summary && !creating" class="muted">
      점수 근거·공시·재무를 3~5줄로 정리해요. 같은 기준일에 한 번 만들면 다른 담당자도 같이 봐요.
    </p>
    <p v-else-if="creating" class="muted" role="status">
      공시와 재무를 읽고 있어요. 10~30초쯤 걸려요.
    </p>

    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>

    <template v-if="summary">
      <ul class="lines">
        <li v-for="(line, i) in summary.lines" :key="i">{{ line }}</li>
      </ul>

      <details v-if="summary.evidence.length > 0" class="evidence">
        <summary>요약에 쓴 공시 {{ summary.evidence.length }}건</summary>
        <ul>
          <li v-for="item in summary.evidence" :key="item.rceptNo">
            <a :href="dartUrl(item.rceptNo)" target="_blank" rel="noopener noreferrer">
              {{ item.title }}
            </a>
            <span v-if="item.disclosedDate" class="muted small">{{ item.disclosedDate }}</span>
          </li>
        </ul>
      </details>

      <p class="muted small notice">
        여신 관리 참고용으로 AI가 공시 데이터를 요약한 것이며 투자 권유가 아닙니다. 원문을
        확인하세요.
        <br />
        {{ summary.baseDate }} 점수 기준, {{ when(summary.createdAt) }}에 {{ summary.model }}로 만듦
      </p>
    </template>
  </section>
</template>

<style scoped>
.ai-summary {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.ai-summary h2,
.ai-summary p {
  margin: 0;
}

.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  max-width: 720px;
}

.small {
  font-size: 13px;
}

.lines {
  max-width: 720px;
  margin: 0;
  padding-left: 1.2em;
  line-height: 1.6;
}

.lines li + li {
  margin-top: var(--space-1);
}

.evidence {
  max-width: 720px;
}

.evidence summary {
  cursor: pointer;
}

.evidence ul {
  margin: var(--space-2) 0 0;
  padding-left: 1.2em;
}

.evidence li {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: baseline;
}

.notice {
  max-width: 720px;
  line-height: 1.5;
}

@media print {
  .head button {
    display: none;
  }
}
</style>
