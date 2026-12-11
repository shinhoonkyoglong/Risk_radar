<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'

import { memberApi } from '@/api/auth'
import { toApiError } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

// 탈퇴 (docs/service-design.md 3장). 되돌릴 수 없으므로 확인 체크를 받는다
const router = useRouter()
const auth = useAuthStore()

const open = ref(false)
const confirmed = ref(false)
const submitting = ref(false)
const errorMessage = ref<string | null>(null)

function cancel() {
  open.value = false
  confirmed.value = false
  errorMessage.value = null
}

async function withdraw() {
  errorMessage.value = null
  submitting.value = true
  try {
    await memberApi.withdraw()
    auth.clear()
    await router.replace({ name: 'login' })
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="section withdrawal">
    <h2>탈퇴</h2>
    <button v-if="!open" type="button" class="btn" @click="open = true">탈퇴하기</button>

    <template v-else>
      <p class="notice">
        담당 기업, 메모, AI 질문 기록, 알림 기록은 즉시 삭제되며 복구할 수 없습니다. 보안 감사
        기록은 개인을 알아볼 수 없는 형태로 보관됩니다.
      </p>
      <label class="confirm">
        <input v-model="confirmed" type="checkbox" />
        위 내용을 확인했고 탈퇴합니다.
      </label>
      <p v-if="errorMessage" class="error-text">{{ errorMessage }}</p>
      <div class="actions">
        <button type="button" class="btn" :disabled="submitting" @click="cancel">취소</button>
        <button
          type="button"
          class="btn btn-danger"
          :disabled="!confirmed || submitting"
          @click="withdraw"
        >
          탈퇴
        </button>
      </div>
    </template>
  </section>
</template>

<style scoped>
.withdrawal {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
}

.notice {
  margin: 0;
  color: var(--color-text-muted);
}

.confirm {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.actions {
  display: flex;
  gap: var(--space-2);
}

.btn-danger {
  border-color: var(--color-danger);
  background: var(--color-danger);
  color: #fff;
}
</style>
