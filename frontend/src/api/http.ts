import axios, { AxiosError, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'

import type { ApiError, ApiResponse } from './types'

/**
 * 모든 API 호출이 쓰는 axios 인스턴스.
 * - 같은 출처(/api)로 부른다. local은 Vite 프록시, dev는 nginx가 백엔드로 넘긴다
 * - Access 토큰은 Authorization 헤더로, Refresh 토큰은 httpOnly 쿠키(Path=/api/auth)로 브라우저가 알아서 보낸다
 */
export const http = axios.create({
  baseURL: '/api',
  timeout: 15_000,
})

/** http가 인증 상태를 알기 위한 연결점. 순환 참조를 피하려고 스토어를 직접 import하지 않는다. */
export interface AuthHooks {
  getAccessToken(): string | null
  /** Access 토큰 재발급. 새 토큰을 받았으면 true */
  refresh(): Promise<boolean>
  /** 재발급까지 실패해 다시 로그인해야 할 때 */
  onSessionExpired(): void
  /** 추가 정보 입력 전(PENDING) 회원이 다른 API를 불렀을 때 */
  onOnboardingRequired(): void
}

let hooks: AuthHooks | null = null

export function setAuthHooks(next: AuthHooks | null) {
  hooks = next
}

/** 로그인·재발급·로그아웃 요청. 이 요청의 401은 재발급으로 다시 시도하지 않는다. */
function isAuthEndpoint(url: string | undefined) {
  return url !== undefined && /^\/?auth\//.test(url)
}

type RetriableConfig = InternalAxiosRequestConfig & { _retried?: boolean }

http.interceptors.request.use((config) => {
  const token = hooks?.getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => response,
  async (error: AxiosError<ApiResponse<unknown>>) => {
    const config = error.config as RetriableConfig | undefined
    const status = error.response?.status
    const code = error.response?.data?.error?.code

    if (config && hooks) {
      if (status === 401 && !config._retried && !isAuthEndpoint(config.url)) {
        config._retried = true
        if (await hooks.refresh()) {
          return http(config)
        }
        hooks.onSessionExpired()
      } else if (status === 403 && code === 'ONBOARDING_REQUIRED') {
        hooks.onOnboardingRequired()
      }
    }
    return Promise.reject(error)
  },
)

/** 공통 응답에서 data만 꺼낸다. */
async function unwrap<T>(request: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  const response = await request
  return response.data.data as T
}

export const api = {
  get: <T>(url: string, config?: AxiosRequestConfig) => unwrap<T>(http.get(url, config)),
  post: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    unwrap<T>(http.post(url, body, config)),
  put: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    unwrap<T>(http.put(url, body, config)),
  patch: <T>(url: string, body?: unknown, config?: AxiosRequestConfig) =>
    unwrap<T>(http.patch(url, body, config)),
  delete: <T>(url: string, config?: AxiosRequestConfig) => unwrap<T>(http.delete(url, config)),
}

const NETWORK_ERROR: ApiError = {
  code: 'NETWORK_ERROR',
  message: '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.',
}

/** 화면에 보여 줄 오류. 백엔드 공통 오류 형식이 아니면 네트워크 오류로 본다. */
export function toApiError(error: unknown): ApiError {
  if (axios.isAxiosError<ApiResponse<unknown>>(error) && error.response?.data?.error) {
    return error.response.data.error
  }
  return NETWORK_ERROR
}
