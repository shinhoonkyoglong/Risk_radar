import { fileURLToPath, URL } from 'node:url'

import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  // 저장소 루트의 .env를 백엔드와 같이 쓴다.
  // 비밀값(KAKAO_CLIENT_SECRET, KAKAO_ADMIN_KEY 등)이 화면 코드에 섞이지 않도록 필요한 두 값만 골라 넘긴다.
  const rootEnv = loadEnv(mode, fileURLToPath(new URL('..', import.meta.url)), '')
  const kakaoRestApiKey = process.env.KAKAO_REST_API_KEY ?? rootEnv.KAKAO_REST_API_KEY ?? ''
  const kakaoRedirectUri =
    process.env.KAKAO_REDIRECT_URI ??
    rootEnv.KAKAO_REDIRECT_URI ??
    'http://localhost:5173/oauth/kakao'

  return {
    plugins: [vue(), vueDevTools()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    define: {
      'import.meta.env.VITE_KAKAO_REST_API_KEY': JSON.stringify(kakaoRestApiKey),
      'import.meta.env.VITE_KAKAO_REDIRECT_URI': JSON.stringify(kakaoRedirectUri),
    },
    server: {
      // 카카오 개발자 콘솔에 등록한 Redirect URI(localhost:5173)와 맞춰야 하므로 포트를 고정한다
      port: 5173,
      strictPort: true,
      // 같은 출처로 운영 (docs/service-design.md 2-2): CORS 없이 Refresh 쿠키가 오가도록 /api를 백엔드로 넘긴다
      proxy: {
        '/api': 'http://localhost:8080',
      },
    },
  }
})
