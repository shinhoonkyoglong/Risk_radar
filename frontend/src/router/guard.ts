import type { RouteLocationNormalized, RouteLocationRaw } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

declare module 'vue-router' {
  interface RouteMeta {
    /** 로그인 없이 볼 수 있는 화면 */
    public?: boolean
    /** 관리자만 */
    admin?: boolean
    /** 화면 제목 (브라우저 탭) */
    title?: string
  }
}

/**
 * 화면 접근 규칙. 백엔드 SecurityConfig와 같은 기준이다.
 * - 로그인 안 함 → 로그인 화면 (가려던 주소를 redirect로)
 * - PENDING(추가 정보 미입력) → 추가 정보 입력 화면만
 * - 관리자 화면 → ADMIN만
 * 화면을 막는 건 편의일 뿐이고, 실제 권한 검사는 백엔드가 한다.
 */
export async function authGuard(to: RouteLocationNormalized): Promise<true | RouteLocationRaw> {
  const auth = useAuthStore()
  await auth.init()

  if (to.meta.public) {
    if (to.name === 'login' && auth.isLoggedIn) {
      return auth.isPending ? { name: 'onboarding' } : { name: 'dashboard' }
    }
    return true
  }

  if (!auth.isLoggedIn) {
    return to.fullPath === '/'
      ? { name: 'login' }
      : { name: 'login', query: { redirect: to.fullPath } }
  }

  if (auth.isPending) {
    return to.name === 'onboarding' ? true : { name: 'onboarding' }
  }
  if (to.name === 'onboarding') {
    return { name: 'dashboard' }
  }

  if (to.meta.admin && !auth.isAdmin) {
    return { name: 'dashboard' }
  }
  return true
}
