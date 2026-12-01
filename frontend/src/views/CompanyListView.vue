<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="기업 목록"
    feature="F101·F102"
    :items="[
      '업종·등급·시장·담당 여부 필터',
      '정렬: 리스크 점수순 / 등급 변동일순 / 기업명순',
      '기업 테이블, 페이징',
    ]"
  />
</template>
