<script setup lang="ts">
import { useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()

async function logout() {
  await auth.logout()
  await router.push({ name: 'login' })
}
</script>

<template>
  <div class="layout">
    <header class="header">
      <RouterLink :to="{ name: 'dashboard' }" class="brand">리스크레이더</RouterLink>
      <nav class="nav">
        <RouterLink :to="{ name: 'dashboard' }">대시보드</RouterLink>
        <RouterLink :to="{ name: 'companies' }">기업 목록</RouterLink>
        <RouterLink :to="{ name: 'notifications' }">알림</RouterLink>
        <RouterLink :to="{ name: 'mypage' }">마이페이지</RouterLink>
        <template v-if="auth.isAdmin">
          <RouterLink :to="{ name: 'admin-rules' }">분류 규칙</RouterLink>
          <RouterLink :to="{ name: 'admin-batch' }">배치 모니터링</RouterLink>
        </template>
      </nav>
      <div class="user">
        <span class="muted">{{ auth.member?.nickname }}</span>
        <button type="button" class="btn" @click="logout">로그아웃</button>
      </div>
    </header>
    <main class="main">
      <RouterView />
    </main>
  </div>
</template>

<style scoped>
.layout {
  min-height: 100vh;
}

.header {
  display: flex;
  align-items: center;
  gap: var(--space-6);
  padding: var(--space-3) var(--space-6);
  border-bottom: 1px solid var(--color-border);
  background: var(--color-surface);
}

.brand {
  font-size: 18px;
  font-weight: 700;
  text-decoration: none;
}

.nav {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: var(--space-4);
}

.nav a {
  color: var(--color-text-muted);
  text-decoration: none;
}

.nav a.router-link-exact-active {
  color: var(--color-primary);
  font-weight: 600;
}

.user {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.main {
  max-width: 1200px;
  margin: 0 auto;
  padding: var(--space-6);
}
</style>
