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
  document.getElementById('rule-editor-anchor')?.scrollIntoView({ block: 'start' })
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
    <div class="page-head">
      <h1>분류 규칙</h1>
      <span v-if="rules.length" class="hint"
        >사용 {{ enabledCount }} / 전체 {{ rules.length }}개</span
      >
    </div>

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
        <span
          v-if="t.key === 'review' && reviewCount"
          class="count"
          :aria-label="`${reviewCount}건`"
          >{{ reviewCount }}</span
        >
      </button>
    </div>

    <template v-if="tab === 'rules'">
      <div id="rule-editor-anchor"></div>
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

      <div class="toolbar">
        <input
          v-model="keyword"
          type="search"
          class="search"
          placeholder="이름·키워드·유형으로 찾기"
          aria-label="규칙 찾기"
        />
        <span class="hint">위에 있을수록 먼저 적용</span>
        <button type="button" class="btn btn-primary" @click="edit('new')">규칙 추가</button>
      </div>

      <p v-if="errorMessage" class="error-text wrap-anywhere" role="alert">{{ errorMessage }}</p>
      <div v-else class="table-wrap" :aria-busy="loading">
        <table class="data-table">
          <thead>
            <tr>
              <th scope="col" class="num">우선순위</th>
              <th scope="col">이름</th>
              <th scope="col">유형 · 심각도</th>
              <th scope="col">포함 키워드 (모두)</th>
              <th scope="col">제외 키워드 (하나라도)</th>
              <th scope="col">제출인</th>
              <th scope="col">수정한 날</th>
              <th scope="col"><span class="sr-only">편집</span></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in shown" :key="r.id" :class="{ off: !r.enabled }">
              <td class="num priority">{{ r.priority }}</td>
              <td class="name">
                <strong>{{ r.name }}</strong>
                <span v-if="!r.enabled" class="off-tag">꺼짐</span>
              </td>
              <td class="nowrap">
                {{ EVENT_TYPE_LABELS[r.eventType] ?? r.eventType }}
                <span class="faint">· {{ SEVERITY_LABELS[r.severity] }}</span>
              </td>
              <td class="keywords">
                <span v-for="k in r.includeKeywords" :key="k" class="kw">{{ k }}</span>
              </td>
              <td class="keywords">
                <span v-for="k in r.excludeKeywords" :key="k" class="kw ex">{{ k }}</span>
              </td>
              <td class="nowrap">{{ FILER_CONDITION_LABELS[r.filerCondition] }}</td>
              <td class="nowrap faint small">
                {{ r.updatedAt.slice(0, 10)
                }}<template v-if="r.updatedBy"><br />{{ r.updatedBy }}</template>
              </td>
              <td class="edit">
                <button type="button" class="link" :aria-label="`${r.name} 수정`" @click="edit(r)">
                  수정
                </button>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-if="!loading && shown.length === 0" class="empty">찾는 규칙이 없어요.</p>
      </div>
    </template>

    <ReviewQueue v-else-if="tab === 'review'" @changed="reviewCount = $event" />
    <ReclassifyPanel v-else @done="loadReviewCount" />
  </section>
</template>

<style scoped>
.rules-page {
  display: flex;
  flex-direction: column;
}

.hint,
.faint {
  color: var(--color-text-faint);
}

.hint {
  font-size: 13px;
}

.small {
  font-size: 12px;
}

/* 탭: 제목 줄 아래 글자 탭, 고른 탭은 밑줄 */
.tabs {
  display: flex;
  gap: var(--space-6);
  margin: var(--space-4) 0 var(--space-6);
  border-bottom: 1px solid var(--color-border);
}

.tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: -1px;
  padding: var(--space-2) 0;
  border: none;
  border-bottom: 2px solid transparent;
  background: none;
  color: var(--color-text-muted);
}

.tab:hover {
  color: var(--color-text);
}

.tab.on {
  border-bottom-color: var(--color-primary);
  color: var(--color-text);
  font-weight: 600;
}

.count {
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

.saved {
  margin: 0 0 var(--space-4);
  color: var(--color-primary);
}

.link {
  padding: 0;
  border: none;
  background: none;
  color: var(--color-primary);
}

.link:hover {
  text-decoration: underline;
}

.saved .link {
  margin-left: var(--space-2);
  text-decoration: underline;
}

/* 찾기·추가: 기업 목록 조건과 같은 연한 바탕 한 칸 */
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius);
  background: var(--color-subtle);
}

.toolbar .hint {
  flex: 1;
}

.search {
  width: 280px;
  min-height: 34px;
  padding: 0 var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  background: var(--color-surface);
}

.search:focus {
  border-color: var(--color-primary);
  outline: none;
  box-shadow: 0 0 0 3px var(--color-primary-soft);
}

.table-wrap {
  position: relative; /* 안의 .sr-only가 화면 폭을 밀어내지 않도록 */
  overflow-x: auto;
}

.data-table td {
  vertical-align: top;
}

.data-table .num {
  padding-right: var(--space-4);
}

.priority {
  color: var(--color-text-muted);
}

.nowrap {
  white-space: nowrap;
}

.name {
  min-width: 140px;
}

.name strong {
  font-weight: 600;
}

.off td,
.off .name strong {
  color: var(--color-text-faint);
}

.off-tag {
  margin-left: 6px;
  padding: 0 4px;
  border: 1px solid var(--color-border);
  border-radius: 3px;
  color: var(--color-text-faint);
  font-size: 11px;
}

/* 키워드: 포함은 연한 회색 칸, 제외는 점선 칸에 흐린 글자 */
.keywords {
  min-width: 160px;
}

.kw {
  display: inline-block;
  margin: 0 4px 4px 0;
  padding: 0 6px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: var(--color-subtle);
  font-size: 13px;
  line-height: 20px;
}

.kw.ex {
  border: 1px dashed #c9ced5;
  background: none;
  color: var(--color-text-muted);
}

.edit {
  text-align: right;
}

.empty {
  margin: 0;
  padding: var(--space-4) 0;
  color: var(--color-text-muted);
  text-align: center;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}

@media (max-width: 640px) {
  .search {
    width: 100%;
  }
}
</style>
