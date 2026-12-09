<script setup lang="ts">
import { onMounted, ref } from 'vue'

import { memberApi } from '@/api/auth'
import { toApiError } from '@/api/http'
import type { NotificationSetting } from '@/api/types'

/** 알림 설정 (F104). 바꾸면 바로 저장하고, 실패하면 되돌린다 */
const setting = ref<NotificationSetting | null>(null)
const saving = ref(false)
const errorMessage = ref<string | null>(null)

onMounted(async () => {
  try {
    setting.value = await memberApi.notificationSetting()
  } catch (error) {
    errorMessage.value = toApiError(error).message
  }
})

async function toggle(key: keyof NotificationSetting) {
  const before = setting.value
  if (!before) {
    return
  }
  errorMessage.value = null
  saving.value = true
  setting.value = { ...before, [key]: !before[key] }
  try {
    setting.value = await memberApi.updateNotificationSetting(setting.value)
  } catch (error) {
    setting.value = before
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="section">
    <h2>알림 설정</h2>
    <p class="muted">담당 기업에 대해서만 알려 드려요.</p>
    <template v-if="setting">
      <label>
        <input
          type="checkbox"
          :checked="setting.gradeDownEnabled"
          :disabled="saving"
          @change="toggle('gradeDownEnabled')"
        />
        등급 하락
      </label>
      <label>
        <input type="checkbox" checked disabled />
        심각한 위험 이벤트 <span class="muted">(항상 알림)</span>
      </label>
      <label>
        <input
          type="checkbox"
          :checked="setting.highEventEnabled"
          :disabled="saving"
          @change="toggle('highEventEnabled')"
        />
        심각도 높은 위험 이벤트
      </label>
    </template>
    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
  </section>
</template>

<style scoped>
.section {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
}

p {
  margin: 0;
}

label {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}
</style>
