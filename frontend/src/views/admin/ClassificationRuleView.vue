<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { adminApi, FILER_CONDITION_LABELS, type Rule } from '@/api/admin'
import { toApiError } from '@/api/http'
import ReclassifyPanel from '@/components/admin/ReclassifyPanel.vue'
import ReviewQueue from '@/components/admin/ReviewQueue.vue'
import RuleEditor from '@/components/admin/RuleEditor.vue'
import { EVENT_TYPE_LABELS, SEVERITY_LABELS } from '@/constants/labels'

/** 분류 규칙 관리 (F214): 규칙 목록·추가·수정, 확인 필요 이벤트 검수, 기간 재분류 */
const TABS = [
  { key: 'rules', label: '분류 규칙' },
  { key: 'review', label: '확인 필요' },
  { key: 'reclassify', label: '재분류' },
] as const
type Tab = (typeof TABS)[number]['key']

const route = useRoute()
const router = useRouter()

const tab = computed<Tab>(() => {
  const value = route.query.tab
  return TABS.some((t) => t.key === value) ? (value as Tab) : 'rules'
})

const rules = ref<Rule[]>([])
const loading = ref(true)
const errorMessage = ref<string | null>(null)
const keyword = ref('')
/** null이면 편집기 닫힘, 'new'면 추가 */
const editing = ref<Rule | 'new' | null>(null)
const reviewCount = ref<number | null>(null)
const savedMessage = ref<string | null>(null)

const shown = computed(() => {
  const k = keyword.value.trim().replace(/[\s·ㆍ]/g, '')
  if (!k) {
    return rules.value
  }
  return rules.value.filter(
    (r) =>
      r.name.replace(/[\s·ㆍ]/g, '').includes(k) ||
      r.includeKeywords.some((w) => w.includes(k)) ||
      EVENT_TYPE_LABELS[r.eventType]?.includes(keyword.value.trim()),
  )
})
const enabledCount = computed(() => rules.value.filter((r) => r.enabled).length)

async function loadRules() {
  loading.value = true
  errorMessage.value = null
  try {
    rules.value = await adminApi.rules()
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    loading.value = false
  }
}

async function loadReviewCount() {
  try {
    reviewCount.value = (await adminApi.needsReview(0, 1)).totalElements
  } catch {
    reviewCount.value = null
  }
}

function select(next: Tab) {
  router.replace({ query: next === 'rules' ? {} : { tab: next } })
}

function edit(rule: Rule | 'new') {
  savedMessage.value = null
  editing.value = rule
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function onSaved(rule: Rule) {
  editing.value = null
  savedMessage.value = `"${rule.name}" 규칙을 저장했어요. 지난 공시에 반영하려면 재분류를 실행하세요.`
  await loadRules()
}

onMounted(() => {
  loadRules()
  loadReviewCount()
})
</script>

<template>
  <section class="rules-page">
    <h1>분류 규칙</h1>

    <div class="tabs" role="tablist" aria-label="분류 규칙 관리">
      <button
        v-for="t in TABS"
        :key="t.key"
        type="button"
        role="tab"
        class="tab"
        :class="{ on: tab === t.key }"
        :aria-selected="tab === t.key"
        @click="select(t.key)"
      >
        {{ t.label }}
        <span v-if="t.key === 'review' && reviewCount" class="count">{{ reviewCount }}</span>
      </button>
    </div>

    <template v-if="tab === 'rules'">
      <RuleEditor
        v-if="editing"
        :key="editing === 'new' ? 'new' : editing.id"
        :rule="editing === 'new' ? null : editing"
        @saved="onSaved"
        @cancel="editing = null"
      />
      <p v-if="savedMessage" class="saved" role="status">
        {{ savedMessage }}
        <button type="button" class="link" @click="select('reclassify')">재분류로 가기</button>
      </p>

      <section class="card" :aria-busy="loading">
        <div class="toolbar">
          <input
            v-model="keyword"
            type="search"
            class="search"
            placeholder="이름·키워드·유형으로 찾기"
            aria-label="규칙 찾기"
          />
          <span class="muted"
            >사용 {{ enabledCount }} / 전체 {{ rules.length }}개 · 위에 있을수록 먼저 적용</span
          >
          <button type="button" class="btn btn-primary" @click="edit('new')">규칙 추가</button>
        </div>
        <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
        <div v-else class="table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">우선순위</th>
                <th scope="col">이름</th>
                <th scope="col">유형 · 심각도</th>
                <th scope="col">포함 키워드 (모두)</th>
                <th scope="col">제외 키워드 (하나라도)</th>
                <th scope="col">제출인</th>
                <th scope="col">수정</th>
                <th scope="col"><span class="sr-only">편집</span></th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in shown" :key="r.id" :class="{ off: !r.enabled }">
                <td class="num">{{ r.priority }}</td>
                <td class="name">
                  {{ r.name }}
                  <span v-if="!r.enabled" class="off-tag">꺼짐</span>
                </td>
                <td class="nowrap">
                  {{ EVENT_TYPE_LABELS[r.eventType] ?? r.eventType }}
                  <span class="muted">· {{ SEVERITY_LABELS[r.severity] }}</span>
                </td>
                <td>
                  <span v-for="k in r.includeKeywords" :key="k" class="kw">{{ k }}</span>
                </td>
                <td>
                  <span v-for="k in r.excludeKeywords" :key="k" class="kw ex">{{ k }}</span>
                </td>
                <td class="nowrap">{{ FILER_CONDITION_LABELS[r.filerCondition] }}</td>
                <td class="nowrap muted small">
                  {{ r.updatedAt.slice(0, 10)
                  }}<template v-if="r.updatedBy"><br />{{ r.updatedBy }}</template>
                </td>
                <td>
                  <button type="button" class="btn small-btn" @click="edit(r)">수정</button>
                </td>
              </tr>
              <tr v-if="!loading && shown.length === 0">
                <td colspan="8" class="muted empty">찾는 규칙이 없어요.</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <ReviewQueue v-else-if="tab === 'review'" @changed="reviewCount = $event" />
    <ReclassifyPanel v-else @done="loadReviewCount" />
  </section>
</template>

<style scoped>
.rules-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

h1 {
  margin: 0;
}

.tabs {
  display: flex;
  gap: var(--space-1);
  border-bottom: 1px solid var(--color-border);
}

.tab {
  margin-bottom: -1px;
  padding: var(--space-2) var(--space-4);
  border: 1px solid transparent;
  border-bottom: none;
  border-radius: var(--radius) var(--radius) 0 0;
  background: none;
  color: var(--color-text-muted);
}

.tab.on {
  border-color: var(--color-border);
  background: var(--color-surface);
  color: var(--color-primary);
  font-weight: 600;
}

.count {
  margin-left: var(--space-1);
  padding: 0 6px;
  border-radius: 999px;
  background: var(--color-danger);
  color: #fff;
  font-size: 12px;
}

.saved {
  margin: 0;
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius);
  background: #e9f5ee;
}

.link {
  padding: 0;
  border: none;
  background: none;
  color: var(--color-primary);
  text-decoration: underline;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.toolbar .muted {
  flex: 1;
  font-size: 13px;
}

.search {
  min-width: 220px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 14px;
}

th,
td {
  padding: var(--space-2);
  border-bottom: 1px solid var(--color-border);
  text-align: left;
  vertical-align: top;
}

th {
  color: var(--color-text-muted);
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
}

.num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.nowrap {
  white-space: nowrap;
}

.small {
  font-size: 12px;
}

.off td {
  color: var(--color-text-muted);
}

.off-tag {
  margin-left: var(--space-1);
  padding: 0 6px;
  border: 1px solid var(--color-border);
  border-radius: 999px;
  font-size: 12px;
}

.kw {
  display: inline-block;
  margin: 0 var(--space-1) var(--space-1) 0;
  padding: 0 6px;
  border-radius: 4px;
  background: #e8eef7;
  font-size: 13px;
}

.kw.ex {
  background: #f6e7e5;
}

.name {
  min-width: 140px;
}

.small-btn {
  white-space: nowrap;
  padding: var(--space-1) var(--space-3);
  font-size: 13px;
}

.empty {
  text-align: center;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
}
</style>
