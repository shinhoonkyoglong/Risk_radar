<script setup lang="ts">
import { ref } from 'vue'

import { adminApi, type ClassificationSummary } from '@/api/admin'
import { toApiError } from '@/api/http'

/** 기간 재분류 (F214): 바꾼 규칙을 지난 공시에 반영한다. 한 번에 366일까지 */
const MAX_DAYS = 366

const emit = defineEmits<{ done: [] }>()

function isoDate(date: Date) {
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000)
  return local.toISOString().slice(0, 10)
}

const today = new Date()
const from = ref(isoDate(new Date(today.getFullYear(), today.getMonth() - 1, today.getDate())))
const to = ref(isoDate(today))
const running = ref(false)
const result = ref<ClassificationSummary | null>(null)
const errorMessage = ref<string | null>(null)

function days() {
  return (Date.parse(to.value) - Date.parse(from.value)) / 86_400_000 + 1
}

async function run() {
  errorMessage.value = null
  result.value = null
  if (!from.value || !to.value || days() < 1) {
    errorMessage.value = '시작일이 종료일보다 늦어요.'
    return
  }
  if (days() > MAX_DAYS) {
    errorMessage.value = `한 번에 ${MAX_DAYS}일까지 재분류할 수 있어요.`
    return
  }
  if (!window.confirm(`${from.value} ~ ${to.value} 공시를 지금 규칙으로 다시 분류할까요?`)) {
    return
  }
  running.value = true
  try {
    result.value = await adminApi.reclassify(from.value, to.value)
    emit('done')
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    running.value = false
  }
}
</script>

<template>
  <section class="panel">
    <p class="intro">
      규칙을 바꾸면 다음 분류부터 쓰여요. 지난 공시에 반영하려면 기간을 골라 다시 분류하세요. 규칙에
      더 이상 걸리지 않는 이벤트는 지워지고, 지난 점수는 다음 점수 계산부터 반영돼요.
    </p>
    <form class="row" @submit.prevent="run">
      <label class="field">
        <span>공시 접수일 시작</span>
        <input v-model="from" type="date" required />
      </label>
      <label class="field">
        <span>끝</span>
        <input v-model="to" type="date" required />
      </label>
      <button type="submit" class="btn btn-primary" :disabled="running">
        {{ running ? '재분류 중… (1년치는 10초 안팎)' : '재분류 실행' }}
      </button>
    </form>
    <p v-if="errorMessage" class="error-text wrap-anywhere" role="alert">{{ errorMessage }}</p>
    <p v-if="result" class="result" role="status">
      <template v-if="result.total === 0">
        처리한 공시가 없어요. 기간에 공시가 없거나, 다른 분류가 실행 중이었을 수 있어요.
      </template>
      <template v-else>
        공시 {{ result.total.toLocaleString() }}건을 다시 분류했어요: 이벤트
        {{ result.classified.toLocaleString() }}건, 확인 필요
        {{ result.needsReview.toLocaleString() }}건, 규칙 미해당
        {{ result.skipped.toLocaleString() }}건
      </template>
    </p>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  max-width: 760px;
}

.intro,
.result {
  margin: 0;
}

.intro {
  color: var(--color-text-muted);
}

/* 기간 고르기: 기업 목록 조건과 같은 연한 바탕 한 칸 */
.row {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: var(--space-3) var(--space-4);
  padding: var(--space-4);
  border-radius: var(--radius);
  background: var(--color-subtle);
}

/* 결과: 왼쪽 선 하나로 */
.result {
  padding: var(--space-2) var(--space-3);
  border-left: 3px solid var(--grade-normal);
}
</style>
