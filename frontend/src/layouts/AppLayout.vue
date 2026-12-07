<script setup lang="ts">
import { computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import { useNotificationStore } from '@/stores/notification'
import { useSystemStatusStore } from '@/stores/systemStatus'
import { baseDateLine } from '@/views/dashboard'

const POLL_MS = 60_000
/** 데이터 기준일은 하루 몇 번만 바뀌므로 드물게 읽는다 */
const STATUS_POLL_MS = 5 * 60_000

const auth = useAuthStore()
const notifications = useNotificationStore()
const systemStatus = useSystemStatusStore()
const baseDates = computed(() => (systemStatus.status ? baseDateLine(systemStatus.status) : null))
const route = useRoute()
const router = useRouter()

let timer: number | undefined
let statusTimer: number | undefined

onMounted(() => {
  timer = window.setInterval(() => {
    if (!document.hidden) {
      notifications.refresh()
    }
  }, POLL_MS)
  systemStatus.refresh()
  statusTimer = window.setInterval(() => {
    if (!document.hidden) {
      systemStatus.refresh()
    }
  }, STATUS_POLL_MS)
})

onUnmounted(() => {
  window.clearInterval(timer)
  window.clearInterval(statusTimer)
  notifications.clear()
  systemStatus.clear()
})

watch(
  () => route.path,
  () => {
    // 로그아웃해 로그인 화면으로 갈 때는 부르지 않는다
    if (auth.isLoggedIn) {
      notifications.refresh()
    }
  },
  { immediate: true },
)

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
        <RouterLink :to="{ name: 'notifications' }">
          알림
          <span
            v-if="notifications.unread > 0"
            class="unread"
            :aria-label="`안 읽은 알림 ${notifications.unread}개`"
          >
            {{ notifications.unread > 99 ? '99+' : notifications.unread }}
          </span>
        </RouterLink>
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
    <div
      v-if="baseDates || systemStatus.status?.message"
      class="status"
      :class="{ warning: systemStatus.status?.delayed }"
      :role="systemStatus.status?.delayed ? 'status' : undefined"
    >
      <span v-if="systemStatus.status?.message" class="message">{{
        systemStatus.status.message
      }}</span>
      <span v-if="baseDates">{{ baseDates }}</span>
    </div>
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
  white-space: nowrap;
  color: var(--color-text-muted);
  text-decoration: none;
}

.nav a.router-link-exact-active {
  color: var(--color-primary);
  font-weight: 600;
}

.unread {
  display: inline-block;
  min-width: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--color-danger);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
  text-align: center;
}

.user {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.status {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-1) var(--space-6);
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-size: 13px;
}

.status.warning {
  background: #fff6e5;
  color: var(--color-text);
}

.status .message {
  margin-right: auto;
  font-weight: 600;
}

.main {
  max-width: 1200px;
  margin: 0 auto;
  padding: var(--space-6);
}

/* 좁은 화면: 메뉴를 둘째 줄로 */
@media (max-width: 700px) {
  .header {
    flex-wrap: wrap;
    justify-content: space-between;
    gap: var(--space-3);
    padding: var(--space-3) var(--space-4);
  }

  .nav {
    flex-basis: 100%;
    order: 1;
  }
}
</style>
