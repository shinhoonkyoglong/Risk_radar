/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 카카오 REST API 키 (인가 요청의 client_id). 저장소 루트 .env의 KAKAO_REST_API_KEY */
  readonly VITE_KAKAO_REST_API_KEY: string
  /** 카카오 Redirect URI. 저장소 루트 .env의 KAKAO_REDIRECT_URI */
  readonly VITE_KAKAO_REDIRECT_URI: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
