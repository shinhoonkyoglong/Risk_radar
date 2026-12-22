<script setup lang="ts">
import { computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import type { ChatScreen } from '@/api/types'
import ChatPanel from '@/components/ChatPanel.vue'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { useNotificationStore } from '@/stores/notification'
import { useSystemStatusStore } from '@/stores/systemStatus'
import { baseDateLine } from '@/views/dashboard'

const POLL_MS = 60_000
/** 데이터 기준일은 하루 몇 번만 바뀌므로 드물게 읽는다 */
const STATUS_POLL_MS = 5 * 60_000

const auth = useAuthStore()
const notifications = useNotificationStore()
const systemStatus = useSystemStatusStore()
const chat = useChatStore()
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
  chat.clear() // 다른 회원이 같은 창에서 로그인해도 대화가 보이지 않게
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

/** AI 질문 패널에 보낼 지금 화면. 기업 상세면 그 기업 */
const chatScreen = computed<ChatScreen>(() => {
  const screen: ChatScreen = {}
  if (typeof route.meta.title === 'string') {
    screen.page = route.meta.title
  }
  if (route.name === 'company-detail' && typeof route.params.corpCode === 'string') {
    screen.corpCode = route.params.corpCode
  }
  return screen
})

async function logout() {
  await auth.logout()
  await router.push({ name: 'login' })
}
</script>

<template>
  <div class="layout" :class="{ 'chat-open': chat.open }">
    <aside class="rail">
      <RouterLink :to="{ name: 'dashboard' }" class="brand">
        리스크레이더
        <small>상장기업 신용위험 조기경보</small>
      </RouterLink>
      <nav class="nav" aria-label="주 메뉴">
        <RouterLink :to="{ name: 'dashboard' }" active-class="" exact-active-class="on"
          >대시보드</RouterLink
        >
        <RouterLink :to="{ name: 'companies' }" active-class="on">기업 목록</RouterLink>
        <RouterLink :to="{ name: 'weekly-report' }" active-class="on">주간 리포트</RouterLink>
        <RouterLink :to="{ name: 'notifications' }" active-class="on">
          알림
          <span
            v-if="notifications.unread > 0"
            class="unread"
            :aria-label="`안 읽은 알림 ${notifications.unread}개`"
          >
            {{ notifications.unread > 99 ? '99+' : notifications.unread }}
          </span>
        </RouterLink>
        <RouterLink :to="{ name: 'mypage' }" active-class="on">마이페이지</RouterLink>
        <template v-if="auth.isAdmin">
          <span class="group">관리</span>
          <RouterLink :to="{ name: 'admin-rules' }" active-class="on">분류 규칙</RouterLink>
          <RouterLink :to="{ name: 'admin-batch' }" active-class="on">배치 모니터링</RouterLink>
        </template>
      </nav>
      <div class="me">
        <div class="who">
          <strong>{{ auth.member?.nickname }}</strong>
          <span>{{ auth.member?.department }}{{ auth.isAdmin ? ' 관리자' : '' }}</span>
        </div>
        <button type="button" class="logout" @click="logout">로그아웃</button>
      </div>
    </aside>

    <div class="content">
      <div
        v-if="baseDates || systemStatus.status?.message"
        class="status"
        :class="{ warning: systemStatus.status?.delayed }"
        :role="systemStatus.status?.delayed ? 'status' : undefined"
      >
        <span v-if="systemStatus.status?.message" class="message">{{
          systemStatus.status.message
        }}</span>
        <span v-if="baseDates" class="dates">
          <span class="dot" aria-hidden="true"></span>
          {{ baseDates }}
        </span>
      </div>
      <main class="main app-main">
        <RouterView />
      </main>
    </div>

    <!-- AI 질문: 화면을 보면서 물어볼 수 있게 오른쪽에 띄운다 -->
    <div v-if="chat.open" class="chat-dock">
      <ChatPanel :screen="chatScreen" @close="chat.open = false" />
    </div>
    <button
      v-else
      type="button"
      class="chat-launcher"
      aria-label="AI 질문 열기"
      @click="chat.open = true"
    >
      AI 질문
    </button>
  </div>
</template>

<style scoped>
.layout {
  display: grid;
  grid-template-columns: 208px minmax(0, 1fr);
  min-height: 100vh;
}

/* 왼쪽 메뉴: 화면 높이에 고정 */
.rail {
  position: sticky;
  top: 0;
  display: flex;
  flex-direction: column;
  height: 100vh;
  padding: 22px 0 18px;
  background: var(--rail-bg);
  color: var(--rail-text);
}

.brand {
  padding: 0 22px 26px;
  color: #fff;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.02em;
  text-decoration: none;
}

.brand small {
  display: block;
  margin-top: 2px;
  color: var(--rail-text);
  font-size: 12px;
  font-weight: 400;
  letter-spacing: 0;
}

.nav {
  display: flex;
  flex-direction: column;
}

.nav a {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 22px;
  color: inherit;
  text-decoration: none;
  white-space: nowrap;
}

.nav a:hover {
  color: #fff;
}

.nav a.on {
  background: rgb(255 255 255 / 7%);
  box-shadow: inset 3px 0 0 var(--rail-active);
  color: #fff;
  font-weight: 600;
}

.nav a:focus-visible {
  outline-color: var(--rail-active);
  outline-offset: -2px;
}

.group {
  margin: 18px 22px 6px;
  color: var(--rail-text-faint);
  font-size: 12px;
}

.unread {
  min-width: 18px;
  padding: 0 6px;
  border-radius: 9px;
  background: var(--color-danger);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  line-height: 18px;
  text-align: center;
}

.me {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-2);
  margin-top: auto;
  padding: 16px 22px 0;
  border-top: 1px solid rgb(255 255 255 / 8%);
  font-size: 13px;
}

.who {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.who strong {
  color: #fff;
  font-weight: 600;
}

.logout {
  padding: 0;
  border: none;
  background: none;
  color: var(--rail-text-faint);
  font-size: 12px;
  text-decoration: underline;
}

.logout:hover {
  color: #fff;
}

/* 데이터 기준일: 화면 오른쪽 위 한 줄 */
.status {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-1) var(--space-4);
  max-width: 1240px;
  padding: var(--space-3) 40px 0;
  color: var(--color-text-muted);
  font-size: 13px;
}

.dates {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--grade-normal);
}

.status.warning {
  margin: var(--space-3) 40px 0;
  padding: var(--space-2) var(--space-3);
  border-left: 3px solid var(--grade-caution);
  background: #fdf3e9;
  color: var(--color-text);
}

.status.warning .dot {
  background: var(--grade-caution);
}

.status .message {
  margin-right: auto;
  font-weight: 600;
}

.main {
  max-width: 1240px;
  padding: var(--space-4) 40px 48px;
}

/* 좁은 화면: 메뉴를 위쪽 가로 막대로 */
/* AI 질문 패널: 넓은 화면에서는 본문 옆에 붙여 화면을 가리지 않고, 좁으면 위에 덮는다 */
.chat-dock {
  position: fixed;
  z-index: 20;
  top: 0;
  right: 0;
  width: min(400px, 100vw);
  height: 100vh;
}

@media (min-width: 1280px) {
  .layout.chat-open {
    grid-template-columns: 208px minmax(0, 1fr) 400px;
  }

  .layout.chat-open .chat-dock {
    position: sticky;
    width: auto;
  }
}

.chat-launcher {
  position: fixed;
  z-index: 20;
  right: 24px;
  bottom: 24px;
  min-height: 40px;
  padding: 0 var(--space-4);
  border: 1px solid var(--color-primary);
  border-radius: 20px;
  background: var(--color-primary);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 2px 8px rgb(23 32 43 / 18%);
}

.chat-launcher:hover {
  background: var(--color-primary-hover);
}

@media print {
  .chat-dock,
  .chat-launcher {
    display: none;
  }
}

@media (max-width: 860px) {
  .layout {
    grid-template-rows: auto 1fr;
    grid-template-columns: minmax(0, 1fr); /* 넓은 표가 화면 폭을 밀어내지 않도록 */
  }

  .rail {
    position: static;
    flex-flow: row wrap;
    align-items: center;
    height: auto;
    padding: 12px 16px;
    gap: 8px 16px;
  }

  .brand {
    padding: 0;
  }

  .brand small,
  .group,
  .who span {
    display: none;
  }

  .me {
    margin: 0 0 0 auto;
    padding: 0;
    border: none;
    align-items: center;
  }

  .nav {
    flex-direction: row;
    flex-basis: 100%;
    order: 1;
    overflow-x: auto;
  }

  .nav a {
    gap: 6px;
    padding: 6px 10px;
  }

  .nav a.on {
    box-shadow: inset 0 -2px 0 var(--rail-active);
  }

  .status,
  .main {
    padding-right: 16px;
    padding-left: 16px;
  }

  .status.warning {
    margin-right: 16px;
    margin-left: 16px;
  }
}

/* 인쇄 (주간 리포트 등): 메뉴와 상태 줄을 빼고 본문만 */
@media print {
  .layout {
    display: block;
    min-height: 0;
  }

  .rail,
  .status {
    display: none;
  }

  .main {
    max-width: none;
    padding: 0;
  }
}
</style>
