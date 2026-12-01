<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'

defineProps<{
  /** DART 고유번호 (8자리 문자열) */
  corpCode: string
}>()
</script>

<template>
  <PagePlaceholder
    title="기업 상세"
    feature="F209"
    :items="[
      '점수·등급 추이',
      '점수 근거',
      '재무비율 추이',
      '주가 차트',
      '이벤트 타임라인',
      '담당 기업 추가',
    ]"
  >
    <p class="muted">고유번호 {{ corpCode }}</p>
  </PagePlaceholder>
</template>
