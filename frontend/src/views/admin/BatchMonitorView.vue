<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="배치 모니터링"
    feature="F212"
    owner="신훈교"
    :items="['Job 실행 이력', '처리·실패 건수', '실패 Job 재실행']"
  />
</template>
