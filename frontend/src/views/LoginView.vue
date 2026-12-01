<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { toApiError } from '@/api/http'
import { buildKakaoAuthorizeUrl, isKakaoConfigured, safeRedirect } from '@/auth/kakao'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const kakaoReady = isKakaoConfigured()
// 개발 서버(npm run dev)에서만 보인다. 백엔드도 local 프로필에서만 dev-login이 열려 있다
const showDevLogin = import.meta.env.DEV

const devMemberId = ref(1)
const devError = ref<string | null>(null)
const devLoading = ref(false)

function redirectTarget() {
  return safeRedirect(route.query.redirect) ?? undefined
}

function loginWithKakao() {
  window.location.href = buildKakaoAuthorizeUrl(redirectTarget())
}

async function devLogin() {
  devError.value = null
  devLoading.value = true
  try {
    await auth.devLogin(devMemberId.value)
    await router.replace(
      auth.isPending ? { name: 'onboarding' } : (redirectTarget() ?? { name: 'dashboard' }),
    )
  } catch (error) {
    devError.value = toApiError(error).message
  } finally {
    devLoading.value = false
  }
}
</script>

<template>
  <div class="page">
    <section class="card login">
      <h1>리스크레이더</h1>
      <p class="muted">상장기업 신용위험 조기경보 서비스</p>

      <button type="button" class="kakao" :disabled="!kakaoReady" @click="loginWithKakao">
        카카오 로그인
      </button>
      <p v-if="!kakaoReady" class="muted small">
        카카오 REST API 키가 없습니다. 저장소 루트 <code>.env</code>의
        <code>KAKAO_REST_API_KEY</code>를 채운 뒤 개발 서버를 다시 켜 주세요.
      </p>

      <form v-if="showDevLogin" class="dev" @submit.prevent="devLogin">
        <h2>개발용 로그인</h2>
        <p class="muted small">로컬 seed 회원: 1 관리자 · 2, 3 담당자 · 4 추가 정보 미입력</p>
        <label class="field">
          회원 번호
          <input v-model.number="devMemberId" type="number" min="1" required />
        </label>
        <button type="submit" class="btn" :disabled="devLoading">로그인</button>
        <p v-if="devError" class="error-text">{{ devError }}</p>
      </form>
    </section>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  min-height: 100vh;
  place-items: center;
  padding: var(--space-6);
}

.login {
  display: flex;
  width: 100%;
  max-width: 400px;
  flex-direction: column;
  gap: var(--space-4);
  text-align: center;
}

.kakao {
  padding: var(--space-3);
  border: none;
  border-radius: var(--radius);
  background: var(--kakao-yellow);
  color: var(--kakao-text);
  font-weight: 600;
}

.small {
  margin: 0;
  font-size: 13px;
}

.dev {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding-top: var(--space-4);
  border-top: 1px dashed var(--color-border);
  text-align: left;
}

.dev h2 {
  font-size: 15px;
}
</style>
