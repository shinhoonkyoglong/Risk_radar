import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'

import type { Member } from '@/api/types'
import { authGuard } from '@/router/guard'
import { routes } from '@/router'
import { useAuthStore } from '@/stores/auth'

function login(overrides: Partial<Member> = {}) {
  const auth = useAuthStore()
  auth.accessToken = 'token'
  auth.member = {
    id: 1,
    nickname: '테스트',
    department: '부서',
    role: 'USER',
    status: 'ACTIVE',
    industryGroups: [],
    ...overrides,
  }
  auth.initialized = true
}

describe('화면 접근 가드', () => {
  let router: Router

  beforeEach(() => {
    setActivePinia(createPinia())
    // 실제 재발급을 부르지 않도록 이미 초기화된 상태로 시작한다
    useAuthStore().initialized = true
    router = createRouter({ history: createMemoryHistory(), routes })
    router.beforeEach(authGuard)
  })

  async function go(path: string) {
    await router.push(path)
    return router.currentRoute.value
  }

  it('로그인 안 하면 로그인 화면으로, 가려던 주소를 기억한다', async () => {
    const route = await go('/companies')
    expect(route.name).toBe('login')
    expect(route.query.redirect).toBe('/companies')
  })

  it('로그인 화면·카카오 콜백은 로그인 없이 열린다', async () => {
    expect((await go('/login')).name).toBe('login')
    expect((await go('/oauth/kakao?code=x')).name).toBe('kakao-callback')
  })

  it('PENDING 회원은 추가 정보 입력 화면만 볼 수 있다', async () => {
    login({ status: 'PENDING' })
    expect((await go('/companies')).name).toBe('onboarding')
    expect((await go('/login')).name).toBe('onboarding')
  })

  it('ACTIVE 회원은 추가 정보 입력 화면 대신 대시보드로 간다', async () => {
    login()
    expect((await go('/onboarding')).name).toBe('dashboard')
    expect((await go('/login')).name).toBe('dashboard')
  })

  it('관리자 화면은 ADMIN만 들어간다', async () => {
    login()
    expect((await go('/admin/rules')).name).toBe('dashboard')

    login({ role: 'ADMIN' })
    expect((await go('/admin/rules')).name).toBe('admin-rules')
  })
})
