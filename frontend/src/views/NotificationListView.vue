<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { toApiError } from '@/api/http'
import { notificationApi } from '@/api/notification'
import type { Notification } from '@/api/types'
import { useNotificationStore } from '@/stores/notification'

/** 알림 목록 (F211). 누르면 읽음 처리하고 기업 상세로 간다 */
const PAGE_SIZE = 20

const route = useRoute()
const router = useRouter()
const store = useNotificationStore()

const rows = ref<Notification[]>([])
const total = ref(0)
const loading = ref(true)
const errorMessage = ref<string | null>(null)

const page = computed(() => {
  const value = Number(route.query.page)
  return Number.isInteger(value) && value > 0 ? value : 0
})
const totalPages = computed(() => Math.ceil(total.value / PAGE_SIZE))

async function load() {
  const current = page.value
  loading.value = true
  errorMessage.value = null
  try {
    const result = await notificationApi.list(current, PAGE_SIZE)
    if (current === page.value) {
      rows.value = result.content
      total.value = result.totalElements
    }
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    loading.value = false
  }
}

watch(
  page,
  () => {
    // 다른 화면으로 떠날 때도 쿼리가 바뀐다
    if (route.name === 'notifications') {
      load()
    }
  },
  { immediate: true },
)

// 화면을 열어 둔 사이 새 알림이 오면 목록도 새로 읽는다
watch(
  () => store.unread,
  (now, before) => {
    if (now > before && !loading.value) {
      load()
    }
  },
)

function move(next: number) {
  return router.push({ query: next > 0 ? { page: String(next) } : {} })
}

function markRead(row: Notification) {
  if (!row.read) {
    row.read = true
    // 화면 이동을 막지 않는다. 실패하면 안 읽은 상태로 남아 다음에 다시 보인다
    store.read(row.id).catch(() => (row.read = false))
  }
}
</script>

<template>
  <section class="notifications">
    <div class="page-head">
      <h1>알림</h1>
    </div>
    <div class="section" :aria-busy="loading">
      <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
      <p v-else-if="!loading && rows.length === 0" class="muted empty">
        아직 알림이 없어요. 담당 기업의 등급이 떨어지거나 심각한 위험 이벤트가 생기면 알려 드려요.
      </p>
      <ul v-else>
        <li v-for="row in rows" :key="row.id" :class="{ unread: !row.read }">
          <RouterLink
            :to="{ name: 'company-detail', params: { corpCode: row.corpCode } }"
            @click="markRead(row)"
          >
            <span class="title">
              <span v-if="!row.read" class="dot" role="img" aria-label="안 읽음"></span>
              {{ row.title }}
            </span>
            <time class="muted" :datetime="row.createdAt">
              {{ row.createdAt.slice(0, 16).replace('T', ' ') }}
            </time>
          </RouterLink>
        </li>
      </ul>

      <nav v-if="totalPages > 1" class="pager" aria-label="페이지">
        <button type="button" class="btn" :disabled="page === 0 || loading" @click="move(page - 1)">
          이전
        </button>
        <span class="muted">{{ page + 1 }} / {{ totalPages }}</span>
        <button
          type="button"
          class="btn"
          :disabled="page + 1 >= totalPages || loading"
          @click="move(page + 1)"
        >
          다음
        </button>
      </nav>
    </div>
  </section>
</template>

<style scoped>
.notifications {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

h1,
.empty {
  margin: 0;
}

ul {
  margin: 0;
  padding: 0;
  list-style: none;
}

li + li {
  border-top: 1px solid var(--color-border);
}

li a {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-1) var(--space-4);
  padding: var(--space-3) 0;
  color: var(--color-text-muted);
  text-decoration: none;
}

li a:hover .title {
  text-decoration: underline;
}

.unread .title {
  color: var(--color-text);
  font-weight: 600;
}

.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-right: var(--space-1);
  border-radius: 50%;
  background: var(--color-danger);
  vertical-align: middle;
}

time {
  font-size: 13px;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  margin-top: var(--space-4);
}
</style>
