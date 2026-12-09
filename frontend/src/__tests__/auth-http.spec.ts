import {
  AxiosError,
  type AxiosAdapter,
  type AxiosResponse,
  type InternalAxiosRequestConfig,
} from 'axios'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { http, setAuthHooks, toApiError } from '@/api/http'
import type { Member, TokenResponse } from '@/api/types'
import { useAuthStore } from '@/stores/auth'

const member: Member = {
  id: 2,
  nickname: '김여신',
  department: '기업여신1부',
  role: 'USER',
  status: 'ACTIVE',
  industryGroups: ['AUTO_PARTS'],
}

function token(value: string): TokenResponse {
  return { accessToken: value, tokenType: 'Bearer', expiresIn: 1800, member }
}

function ok(config: InternalAxiosRequestConfig, data: unknown): AxiosResponse {
  return {
    data: { success: true, data, error: null },
    status: 200,
    statusText: 'OK',
    headers: {},
    config,
  }
}

function fail(config: InternalAxiosRequestConfig, status: number, code: string): never {
  const response = {
    data: { success: false, data: null, error: { code, message: code } },
    status,
    statusText: '',
    headers: {},
    config,
  } as AxiosResponse
  throw new AxiosError(code, String(status), config, null, response)
}

/** 백엔드 흉내: 유효한 Access 토큰은 하나뿐이고, /auth/refresh가 새 토큰을 준다. */
function fakeBackend(options: { refreshSucceeds: boolean }) {
  let validToken = 'new-token'
  const calls: string[] = []
  const adapter: AxiosAdapter = async (config) => {
    calls.push(config.url ?? '')
    if (config.url === '/auth/refresh') {
      if (!options.refreshSucceeds) fail(config, 401, 'INVALID_REFRESH_TOKEN')
      return ok(config, token(validToken))
    }
    if (config.headers.Authorization !== `Bearer ${validToken}`) {
      fail(config, 401, 'UNAUTHORIZED')
    }
    if (config.url === '/pending-only') fail(config, 403, 'ONBOARDING_REQUIRED')
    return ok(config, { url: config.url })
  }
  return {
    adapter,
    calls,
    rotate(next: string) {
      validToken = next
    },
  }
}

describe('http + 인증 스토어', () => {
  const onSessionExpired = vi.fn<() => void>()
  const onOnboardingRequired = vi.fn<() => void>()

  beforeEach(() => {
    setActivePinia(createPinia())
    const auth = useAuthStore()
    setAuthHooks({
      getAccessToken: () => auth.accessToken,
      refresh: () => auth.refresh(),
      onSessionExpired,
      onOnboardingRequired,
    })
  })

  afterEach(() => {
    setAuthHooks(null)
    http.defaults.adapter = undefined
    vi.clearAllMocks()
  })

  it('Access 토큰이 만료되면 한 번 재발급하고 원래 요청을 다시 보낸다', async () => {
    const backend = fakeBackend({ refreshSucceeds: true })
    http.defaults.adapter = backend.adapter
    const auth = useAuthStore()
    auth.accessToken = 'expired-token'

    const response = await http.get('/members/me')

    expect(response.data.data).toEqual({ url: '/members/me' })
    expect(auth.accessToken).toBe('new-token')
    expect(backend.calls).toEqual(['/members/me', '/auth/refresh', '/members/me'])
  })

  it('동시에 401이 여러 개 와도 재발급은 한 번만 한다', async () => {
    const backend = fakeBackend({ refreshSucceeds: true })
    http.defaults.adapter = backend.adapter
    useAuthStore().accessToken = 'expired-token'

    await Promise.all([http.get('/a'), http.get('/b'), http.get('/c')])

    expect(backend.calls.filter((url) => url === '/auth/refresh')).toHaveLength(1)
  })

  it('재발급도 실패하면 로그아웃 상태로 만들고 로그인 화면으로 보낸다', async () => {
    http.defaults.adapter = fakeBackend({ refreshSucceeds: false }).adapter
    const auth = useAuthStore()
    auth.accessToken = 'expired-token'
    auth.member = member

    await expect(http.get('/members/me')).rejects.toBeInstanceOf(AxiosError)

    expect(auth.isLoggedIn).toBe(false)
    expect(onSessionExpired).toHaveBeenCalledOnce()
  })

  it('재발급 요청 자체의 401은 다시 재발급하지 않는다', async () => {
    const backend = fakeBackend({ refreshSucceeds: false })
    http.defaults.adapter = backend.adapter

    await useAuthStore().init()

    expect(backend.calls).toEqual(['/auth/refresh'])
    expect(useAuthStore().initialized).toBe(true)
    expect(onSessionExpired).not.toHaveBeenCalled()
  })

  it('PENDING 회원이 막힌 API를 부르면 추가 정보 입력으로 보낸다', async () => {
    http.defaults.adapter = fakeBackend({ refreshSucceeds: true }).adapter
    useAuthStore().accessToken = 'new-token'

    await expect(http.get('/pending-only')).rejects.toBeInstanceOf(AxiosError)

    expect(onOnboardingRequired).toHaveBeenCalledOnce()
  })

  it('백엔드 공통 오류는 그대로, 그 밖의 오류는 네트워크 오류로 보여 준다', async () => {
    http.defaults.adapter = fakeBackend({ refreshSucceeds: true }).adapter
    useAuthStore().accessToken = 'new-token'
    const apiError = await http.get('/pending-only').catch((e: unknown) => e)

    expect(toApiError(apiError).code).toBe('ONBOARDING_REQUIRED')
    expect(toApiError(new Error('boom')).code).toBe('NETWORK_ERROR')
  })
})
