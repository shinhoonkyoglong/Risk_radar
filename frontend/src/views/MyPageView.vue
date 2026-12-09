<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { memberApi } from '@/api/auth'
import { toApiError } from '@/api/http'
import type { IndustryGroup } from '@/api/types'
import IndustryGroupPicker from '@/components/IndustryGroupPicker.vue'
import NotificationSettingSection from '@/components/NotificationSettingSection.vue'
import PortfolioSection from '@/components/PortfolioSection.vue'
import WithdrawalSection from '@/components/WithdrawalSection.vue'
import { INDUSTRY_GROUP_LABELS, MEMBER_ROLE_LABELS } from '@/constants/labels'
import { useAuthStore } from '@/stores/auth'

// 마이페이지 (F104)
const auth = useAuthStore()

const editing = ref(false)
const department = ref('')
const industryGroups = ref<IndustryGroup[]>([])
const saving = ref(false)
const errorMessage = ref<string | null>(null)

const industryText = computed(() => {
  const groups = auth.member?.industryGroups ?? []
  return groups.length === 0 ? '없음' : groups.map((g) => INDUSTRY_GROUP_LABELS[g]).join(', ')
})

watch(
  editing,
  (on) => {
    if (on && auth.member) {
      department.value = auth.member.department ?? ''
      industryGroups.value = [...auth.member.industryGroups]
      errorMessage.value = null
    }
  },
  { immediate: true },
)

async function save() {
  errorMessage.value = null
  saving.value = true
  try {
    auth.setMember(
      await memberApi.updateProfile({
        department: department.value.trim(),
        industryGroups: industryGroups.value,
      }),
    )
    editing.value = false
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="mypage">
    <div class="page-head">
      <h1>마이페이지</h1>
    </div>

    <div v-if="auth.member" class="section">
      <h2>내 정보</h2>

      <dl v-if="!editing" class="info">
        <dt>닉네임</dt>
        <dd>{{ auth.member.nickname ?? '-' }}</dd>
        <dt>권한</dt>
        <dd>{{ MEMBER_ROLE_LABELS[auth.member.role] }}</dd>
        <dt>부서</dt>
        <dd>{{ auth.member.department }}</dd>
        <dt>담당 업종</dt>
        <dd>{{ industryText }}</dd>
      </dl>

      <form v-else class="edit" @submit.prevent="save">
        <label class="field">
          부서
          <input v-model="department" type="text" maxlength="50" required />
        </label>
        <div class="field">
          담당 업종
          <IndustryGroupPicker v-model="industryGroups" />
        </div>
        <p v-if="errorMessage" class="error-text">{{ errorMessage }}</p>
        <div class="actions">
          <button type="button" class="btn" @click="editing = false">취소</button>
          <button type="submit" class="btn btn-primary" :disabled="saving || !department.trim()">
            저장
          </button>
        </div>
      </form>

      <button v-if="!editing" type="button" class="btn" @click="editing = true">수정</button>
    </div>

    <PortfolioSection />
    <NotificationSettingSection />

    <WithdrawalSection />
  </section>
</template>

<style scoped>
.mypage,
.section,
.edit {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.section {
  align-items: flex-start;
}

.edit {
  width: 100%;
}

.info {
  display: grid;
  grid-template-columns: 100px 1fr;
  gap: var(--space-2) var(--space-4);
  margin: 0;
}

.info dt {
  color: var(--color-text-muted);
}

.info dd {
  margin: 0;
}

.actions {
  display: flex;
  gap: var(--space-2);
}
</style>
