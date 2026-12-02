// 카카오 인가 코드 요청 (docs/service-design.md 2-1)
// 인가 요청에 무작위 state를 실어 보내고, 돌아왔을 때 같은 값인지 확인한다 (로그인 CSRF 방지).

const AUTHORIZE_URL = 'https://kauth.kakao.com/oauth/authorize'
const STATE_KEY = 'riskradar.kakao.state'
const REDIRECT_KEY = 'riskradar.login.redirect'

export function isKakaoConfigured(): boolean {
  return import.meta.env.VITE_KAKAO_REST_API_KEY !== ''
}

/** 카카오 로그인 페이지 주소. 로그인 뒤 돌아갈 화면은 세션 저장소에 잠깐 둔다. */
export function buildKakaoAuthorizeUrl(redirectAfterLogin?: string): string {
  const state = crypto.randomUUID()
  sessionStorage.setItem(STATE_KEY, state)
  if (redirectAfterLogin) {
    sessionStorage.setItem(REDIRECT_KEY, redirectAfterLogin)
  } else {
    sessionStorage.removeItem(REDIRECT_KEY)
  }

  const params = new URLSearchParams({
    response_type: 'code',
    client_id: import.meta.env.VITE_KAKAO_REST_API_KEY,
    redirect_uri: import.meta.env.VITE_KAKAO_REDIRECT_URI,
    state,
  })
  return `${AUTHORIZE_URL}?${params}`
}

/** 돌아온 state가 보낸 값과 같은지 확인한다. 한 번만 쓸 수 있다. */
export function consumeKakaoState(returned: string | null): boolean {
  const saved = sessionStorage.getItem(STATE_KEY)
  sessionStorage.removeItem(STATE_KEY)
  return saved !== null && saved === returned
}

/** 로그인 전에 가려던 화면. 한 번만 쓸 수 있다. */
export function consumeLoginRedirect(): string | null {
  const saved = sessionStorage.getItem(REDIRECT_KEY)
  sessionStorage.removeItem(REDIRECT_KEY)
  return safeRedirect(saved)
}

/** 앱 안의 경로만 허용한다 (//evil.com 같은 외부 주소로 보내지 않도록). */
export function safeRedirect(path: unknown): string | null {
  if (
    typeof path !== 'string' ||
    !path.startsWith('/') ||
    path.startsWith('//') ||
    path.startsWith('/\\')
  ) {
    return null
  }
  return path
}
