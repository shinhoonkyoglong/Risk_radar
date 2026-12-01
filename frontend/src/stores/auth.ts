import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import { authApi } from '@/api/auth'
import type { Member, TokenResponse } from '@/api/types'
import { withRefreshLock } from '@/auth/refreshLock'

/**
 * 로그인 상태.
 * Access 토큰은 이 스토어의 메모리에만 둔다 (localStorage 안 씀, XSS 대비. docs/service-design.md 2-2).
 * 새로고침하면 사라지므로 앱 시작 때 init()이 Refresh 쿠키로 한 번 재발급한다.
 */
export const useAuthStore = defineStore('auth', () => {
  const accessToken = ref<string | null>(null)
  const member = ref<Member | null>(null)
  const initialized = ref(false)

  const isLoggedIn = computed(() => accessToken.value !== null && member.value !== null)
  const isPending = computed(() => member.value?.status === 'PENDING')
  const isAdmin = computed(() => member.value?.role === 'ADMIN')

  function applyToken(response: TokenResponse) {
    accessToken.value = response.accessToken
    member.value = response.member
    initialized.value = true
  }

  function clear() {
    accessToken.value = null
    member.value = null
  }

  // 같은 탭에서 동시에 401이 여러 개 와도 재발급은 한 번만
  let refreshing: Promise<boolean> | null = null

  function refresh(): Promise<boolean> {
    refreshing ??= withRefreshLock(() => authApi.refresh())
      .then((response) => {
        applyToken(response)
        return true
      })
      .catch(() => {
        clear()
        return false
      })
      .finally(() => {
        refreshing = null
      })
    return refreshing
  }

  let initializing: Promise<void> | null = null

  /** 앱 시작 때 한 번. Refresh 쿠키가 없거나 만료됐으면 로그아웃 상태로 시작한다. */
  function init(): Promise<void> {
    if (initialized.value) {
      return Promise.resolve()
    }
    initializing ??= refresh().then(() => {
      initialized.value = true
    })
    return initializing
  }

  async function loginWithKakao(code: string) {
    applyToken(await authApi.kakaoLogin(code))
  }

  async function devLogin(memberId: number) {
    applyToken(await authApi.devLogin(memberId))
  }

  async function logout() {
    try {
      await authApi.logout()
    } finally {
      clear()
    }
  }

  function setMember(next: Member) {
    member.value = next
  }

  return {
    accessToken,
    member,
    initialized,
    isLoggedIn,
    isPending,
    isAdmin,
    init,
    refresh,
    loginWithKakao,
    devLogin,
    logout,
    clear,
    setMember,
  }
})
