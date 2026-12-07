<script setup lang="ts">
import type { RiskGrade } from '@/api/types'
import { RISK_GRADE_LABELS } from '@/constants/labels'

/**
 * 리스크 등급 표시. 점수 계산 전(null)이면 "산정 전".
 * 기본은 표 안에 쓰는 색 네모 + 글자, solid면 색을 채운 배지 (기업 상세 머리처럼 강조할 때)
 */
defineProps<{ grade: RiskGrade | null; solid?: boolean }>()
</script>

<template>
  <span class="badge" :class="[grade ? `grade-${grade.toLowerCase()}` : 'none', { solid }]">{{
    grade ? RISK_GRADE_LABELS[grade] : '산정 전'
  }}</span>
</template>

<style scoped>
.badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-text);
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
}

.badge::before {
  content: '';
  width: 9px;
  height: 9px;
  border-radius: 2px;
  background: var(--c);
}

.grade-normal {
  --c: var(--grade-normal);
}

.grade-watch {
  --c: var(--grade-watch);
}

.grade-caution {
  --c: var(--grade-caution);
}

.grade-danger {
  --c: var(--grade-danger);
}

.none {
  --c: transparent;
  color: var(--color-text-faint);
  font-weight: 400;
}

.none::before {
  border: 1px dashed var(--color-text-faint);
}

.solid {
  padding: 3px 10px;
  border-radius: var(--radius);
  background: var(--c);
  color: #fff;
  font-weight: 600;
}

.solid::before {
  display: none;
}

.solid.grade-watch {
  color: #2b2208; /* 노란 바탕에 흰 글자는 잘 안 보인다 */
}

.solid.none {
  border: 1px solid var(--color-border);
  background: none;
  color: var(--color-text-faint);
}
</style>
