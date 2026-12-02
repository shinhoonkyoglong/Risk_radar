# 리스크레이더 프런트엔드

Vue 3 + TypeScript + Vite, Pinia, Vue Router, Axios, Chart.js. 컴포넌트 라이브러리 없이 CSS 변수(`src/assets/main.css`)로 맞춘다.

## 실행

Node.js `^22.18.0` 또는 `>=24.12.0`이 필요하다 (Vite 8).

```bash
npm install
npm run dev          # http://localhost:5173 (포트 고정: 카카오 Redirect URI와 맞춤)
npm run test:unit    # Vitest
npm run lint         # oxlint + ESLint
npm run build        # 타입 검사 + 빌드
```

- 백엔드(`localhost:8080`)를 먼저 띄운다. `/api` 요청은 Vite 프록시가 백엔드로 넘긴다 (같은 출처, CORS 설정 없음)
- 카카오 키는 **저장소 루트 `.env`**의 `KAKAO_REST_API_KEY`, `KAKAO_REDIRECT_URI`를 그대로 쓴다. `vite.config.ts`가 이 두 값만 골라 화면에 넘기므로 다른 비밀값은 번들에 들어가지 않는다
- 카카오 키 없이 개발할 때: 로그인 화면의 **개발용 로그인**(개발 서버에서만 보임)에 로컬 seed 회원 번호를 넣는다. 1 관리자, 2·3 담당자, 4 추가 정보 미입력

## 구조

| 위치 | 내용 |
|---|---|
| `src/api/http.ts` | axios 인스턴스. Access 토큰 헤더, 401이면 한 번 재발급 후 재시도, `ONBOARDING_REQUIRED`면 추가 정보 입력 화면으로 |
| `src/api/types.ts` | 백엔드 공통 응답·DTO·코드 타입. 백엔드를 바꾸면 같이 고친다 |
| `src/api/auth.ts` | 인증·회원 API |
| `src/stores/auth.ts` | 로그인 상태. Access 토큰은 메모리에만 두고 새로고침하면 Refresh 쿠키로 다시 받는다 |
| `src/auth/` | 카카오 인가 요청(state 확인), 탭 간 재발급 잠금, http와 스토어 연결 |
| `src/router/` | 화면 목록(README 11장)과 접근 가드(로그인·PENDING·관리자) |
| `src/constants/labels.ts` | 공통 코드 표시명 (업종, 등급, 권한) |
| `src/views/` | 화면. 아직 안 만든 화면은 `PagePlaceholder`로 구성 요소만 적어 두었다 |

## 인증 흐름

자세한 규칙은 [서비스 설계](../docs/service-design.md) 2장.

1. 로그인 화면 → 카카오 인가 페이지 (무작위 `state`를 세션 저장소에 저장)
2. 카카오가 `/oauth/kakao?code=...&state=...`로 돌려보냄 → `state` 확인 → `POST /api/auth/kakao`
3. 응답 `member.status`가 `PENDING`이면 추가 정보 입력, 아니면 가려던 화면(없으면 대시보드)
4. 앱을 새로 열면 `POST /api/auth/refresh`를 한 번 불러 로그인 상태를 되살린다
5. 재발급은 [Web Locks](https://developer.mozilla.org/docs/Web/API/Web_Locks_API)로 브라우저 전체에서 한 번에 하나만 한다. 탭 두 개가 같은 Refresh 토큰을 동시에 쓰면 서버가 탈취로 보고 모든 토큰을 폐기하기 때문
