<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { toApiError } from '@/api/http'
import { consumeKakaoState, consumeLoginRedirect } from '@/auth/kakao'
import { useAuthStore } from '@/stores/auth'

// 카카오가 인가 코드를 붙여 돌려보내는 화면 (KAKAO_REDIRECT_URI)
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const errorMessage = ref<string | null>(null)

function queryValue(key: string): string | null {
  const value = route.query[key]
  return typeof value === 'string' ? value : null
}

onMounted(async () => {
  const code = queryValue('code')
  const stateMatches = consumeKakaoState(queryValue('state'))
  const redirect = consumeLoginRedirect()

  if (queryValue('error')) {
    // 사용자가 동의 화면에서 취소한 경우 등
    errorMessage.value = '카카오 로그인이 취소되었습니다.'
    return
  }
  if (!code || !stateMatches) {
    errorMessage.value = '로그인 요청이 올바르지 않습니다. 다시 시도해 주세요.'
    return
  }

  try {
    await auth.loginWithKakao(code)
    await router.replace(
      auth.isPending ? { name: 'onboarding' } : (redirect ?? { name: 'dashboard' }),
    )
  } catch (error) {
    errorMessage.value = toApiError(error).message
  }
})
</script>

<template>
  <div class="page">
    <section class="card">
      <template v-if="errorMessage">
        <p class="error-text">{{ errorMessage }}</p>
        <RouterLink :to="{ name: 'login' }" class="btn">로그인 화면으로</RouterLink>
      </template>
      <p v-else class="muted">로그인 중입니다…</p>
    </section>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  min-height: 100vh;
  place-items: center;
}

.card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-4);
}
</style>
