<script setup lang="ts">
/** 아직 만들지 않은 화면. 구현할 때 이 컴포넌트를 지우고 실제 내용으로 바꾼다. */
defineProps<{
  title: string
  /** README 기능 번호 (예: F210) */
  feature?: string
  /** 화면 구성 요소 (README 11장) */
  items: string[]
  owner?: string
}>()
</script>

<template>
  <section class="placeholder">
    <div class="page-head">
      <h1>{{ title }}</h1>
      <span class="muted">
        준비 중인 화면입니다<template v-if="feature"> ({{ feature }})</template
        ><template v-if="owner">, 담당 {{ owner }}</template>
      </span>
    </div>
    <ul>
      <li v-for="item in items" :key="item">{{ item }}</li>
    </ul>
    <slot />
  </section>
</template>

<style scoped>
.placeholder {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

ul {
  margin: var(--space-2) 0 0;
  padding-left: 20px;
  color: var(--color-text-muted);
  line-height: 1.9;
}
</style>
