<script setup lang="ts">
import { INDUSTRY_GROUPS, type IndustryGroup } from '@/api/types'
import { INDUSTRY_GROUP_LABELS } from '@/constants/labels'

/** 담당 업종 여러 개 선택 (F103) */
const selected = defineModel<IndustryGroup[]>({ required: true })
</script>

<template>
  <div class="picker" role="group">
    <label v-for="group in INDUSTRY_GROUPS" :key="group" class="option">
      <input v-model="selected" type="checkbox" :value="group" />
      {{ INDUSTRY_GROUP_LABELS[group] }}
    </label>
  </div>
</template>

<style scoped>
.picker {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: var(--space-2);
}

.option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
}
</style>
