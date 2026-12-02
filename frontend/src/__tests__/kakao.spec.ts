import { beforeEach, describe, expect, it } from 'vitest'

import {
  buildKakaoAuthorizeUrl,
  consumeKakaoState,
  consumeLoginRedirect,
  safeRedirect,
} from '@/auth/kakao'

describe('카카오 인가 요청', () => {
  beforeEach(() => sessionStorage.clear())

  it('state를 실어 보내고, 돌아온 값이 같을 때만 한 번 통과한다', () => {
    const url = new URL(buildKakaoAuthorizeUrl())
    const state = url.searchParams.get('state')

    expect(url.origin + url.pathname).toBe('https://kauth.kakao.com/oauth/authorize')
    expect(url.searchParams.get('response_type')).toBe('code')
    expect(state).toBeTruthy()

    expect(consumeKakaoState(state)).toBe(true)
    // 같은 state를 두 번 쓸 수 없다
    expect(consumeKakaoState(state)).toBe(false)

    // 다른 값이 돌아오면 실패하고, 저장한 값도 버린다
    const next = new URL(buildKakaoAuthorizeUrl()).searchParams.get('state')
    expect(consumeKakaoState('other')).toBe(false)
    expect(consumeKakaoState(next)).toBe(false)
  })

  it('로그인 뒤 돌아갈 화면을 기억했다가 한 번 꺼낸다', () => {
    buildKakaoAuthorizeUrl('/companies?grade=DANGER')
    expect(consumeLoginRedirect()).toBe('/companies?grade=DANGER')
    expect(consumeLoginRedirect()).toBeNull()
  })

  it('앱 밖 주소로는 보내지 않는다', () => {
    expect(safeRedirect('/mypage')).toBe('/mypage')
    expect(safeRedirect('//evil.example')).toBeNull()
    expect(safeRedirect('/\\evil.example')).toBeNull()
    expect(safeRedirect('https://evil.example')).toBeNull()
    expect(safeRedirect(['/a'])).toBeNull()
  })
})
