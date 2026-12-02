import type { Router } from 'vue-router'

import { setAuthHooks } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

/** http 클라이언트가 401·403을 받았을 때 할 일을 인증 스토어·라우터와 연결한다. */
export function connectAuth(router: Router) {
  const auth = useAuthStore()

  setAuthHooks({
    getAccessToken: () => auth.accessToken,
    refresh: () => auth.refresh(),
    onSessionExpired: () => {
      auth.clear()
      const current = router.currentRoute.value
      if (!current.meta.public) {
        void router.push({ name: 'login', query: { redirect: current.fullPath } })
      }
    },
    onOnboardingRequired: () => {
      // 서버 기준이 맞다. 가드가 추가 정보 입력 화면을 막지 않도록 화면 쪽 상태도 맞춘다
      if (auth.member && auth.member.status !== 'PENDING') {
        auth.setMember({ ...auth.member, status: 'PENDING' })
      }
      void router.push({ name: 'onboarding' })
    },
  })
}
