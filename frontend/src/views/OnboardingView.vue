<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'

import { memberApi } from '@/api/auth'
import { toApiError } from '@/api/http'
import type { IndustryGroup } from '@/api/types'
import IndustryGroupPicker from '@/components/IndustryGroupPicker.vue'
import { useAuthStore } from '@/stores/auth'

// 최초 로그인 뒤 추가 정보 입력 (F103, docs/service-design.md 2-1)
const router = useRouter()
const auth = useAuthStore()

const department = ref('')
const industryGroups = ref<IndustryGroup[]>([])
const privacyAgreed = ref(false)
const submitting = ref(false)
const errorMessage = ref<string | null>(null)

const canSubmit = computed(
  () => department.value.trim() !== '' && privacyAgreed.value && !submitting.value,
)

async function submit() {
  errorMessage.value = null
  submitting.value = true
  try {
    const member = await memberApi.onboarding({
      department: department.value.trim(),
      industryGroups: industryGroups.value,
      privacyAgreed: privacyAgreed.value,
    })
    auth.setMember(member)
    await router.replace({ name: 'dashboard' })
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    submitting.value = false
  }
}

async function logout() {
  await auth.logout()
  await router.push({ name: 'login' })
}
</script>

<template>
  <div class="page">
    <form class="card form" @submit.prevent="submit">
      <h1>추가 정보 입력</h1>
      <p class="muted">
        <template v-if="auth.member?.nickname">{{ auth.member.nickname }}님, </template>서비스를
        쓰려면 아래 정보를 입력해 주세요.
      </p>

      <label class="field">
        부서
        <input
          v-model="department"
          type="text"
          maxlength="50"
          placeholder="예: 기업여신1부"
          required
        />
      </label>

      <div class="field">
        담당 업종 (여러 개 선택, 없으면 비워 두기)
        <IndustryGroupPicker v-model="industryGroups" />
      </div>

      <label class="agree">
        <input v-model="privacyAgreed" type="checkbox" />
        개인정보(카카오 닉네임, 부서) 수집·이용에 동의합니다. 탈퇴하면 즉시 파기합니다.
      </label>

      <p v-if="errorMessage" class="error-text">{{ errorMessage }}</p>

      <div class="actions">
        <button type="button" class="btn" @click="logout">로그아웃</button>
        <button type="submit" class="btn btn-primary" :disabled="!canSubmit">시작하기</button>
      </div>
    </form>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  min-height: 100vh;
  place-items: center;
  padding: var(--space-6);
}

.form {
  display: flex;
  width: 100%;
  max-width: 720px;
  flex-direction: column;
  gap: var(--space-4);
}

.agree {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

.actions {
  display: flex;
  justify-content: space-between;
}
</style>
