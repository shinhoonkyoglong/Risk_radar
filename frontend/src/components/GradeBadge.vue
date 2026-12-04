<script setup lang="ts">
import type { RiskGrade } from '@/api/types'
import { RISK_GRADE_LABELS } from '@/constants/labels'

/** 리스크 등급 표시. 점수 계산 전(null)이면 "산정 전" */
defineProps<{ grade: RiskGrade | null }>()
</script>

<template>
  <span v-if="grade" class="badge" :class="`grade-${grade.toLowerCase()}`">{{
    RISK_GRADE_LABELS[grade]
  }}</span>
  <span v-else class="badge none">산정 전</span>
</template>

<style scoped>
.badge {
  display: inline-block;
  min-width: 48px;
  padding: 2px var(--space-2);
  border-radius: 999px;
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  text-align: center;
  white-space: nowrap;
}

.grade-normal {
  background: var(--grade-normal);
}

.grade-watch {
  background: var(--grade-watch);
  color: var(--color-text); /* 노란 배경에 흰 글자는 잘 안 보인다 */
}

.grade-caution {
  background: var(--grade-caution);
}

.grade-danger {
  background: var(--grade-danger);
}

.none {
  border: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-weight: 400;
}
</style>
