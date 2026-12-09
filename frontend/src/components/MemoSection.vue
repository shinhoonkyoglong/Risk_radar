<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'

import { toApiError } from '@/api/http'
import { MEMO_MAX_LENGTH, memoApi } from '@/api/memo'
import type { CompanyMemo } from '@/api/types'

/** 기업 상세의 내 메모 (F215). 작성한 회원만 본다 */
const props = defineProps<{ corpCode: string }>()

const PAGE_SIZE = 20

const memos = ref<CompanyMemo[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref<string | null>(null)

const draft = ref('')
const saving = ref(false)

const editingId = ref<number | null>(null)
const editDraft = ref('')

const hasMore = computed(() => memos.value.length < total.value)

/** 앞뒤 공백을 지우고 1~1000자 (서버와 같은 기준) */
function writable(text: string) {
  const length = text.trim().length
  return length > 0 && length <= MEMO_MAX_LENGTH
}

/** "2026-12-09T14:05:00+09:00" → "2026-12-09 14:05" */
function when(value: string) {
  return value.slice(0, 16).replace('T', ' ')
}

let loadSeq = 0
async function load(corpCode: string, page: number) {
  const seq = ++loadSeq
  loading.value = true
  errorMessage.value = null
  try {
    const result = await memoApi.list(corpCode, page, PAGE_SIZE)
    if (seq !== loadSeq) {
      return
    }
    if (page === 0) {
      memos.value = result.content
    } else {
      // 이 화면에서 새로 쓴 메모 때문에 다음 쪽이 한 칸씩 밀려 겹칠 수 있어 id로 거른다
      const seen = new Set(memos.value.map((m) => m.id))
      memos.value = [...memos.value, ...result.content.filter((m) => !seen.has(m.id))]
    }
    total.value = result.totalElements
  } catch (error) {
    if (seq === loadSeq) {
      errorMessage.value = toApiError(error).message
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

watch(
  () => props.corpCode,
  (corpCode) => {
    memos.value = []
    total.value = 0
    draft.value = ''
    editingId.value = null
    load(corpCode, 0)
  },
  { immediate: true },
)

function loadMore() {
  load(props.corpCode, Math.floor(memos.value.length / PAGE_SIZE))
}

async function add() {
  if (!writable(draft.value)) {
    return
  }
  saving.value = true
  errorMessage.value = null
  try {
    const created = await memoApi.create(props.corpCode, draft.value)
    memos.value = [created, ...memos.value]
    total.value += 1
    draft.value = ''
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}

/** 수정 칸을 열면 커서를 그 칸 글 끝에 둔다 (새 메모 칸에 입력이 들어가지 않도록) */
async function startEdit(memo: CompanyMemo) {
  editingId.value = memo.id
  editDraft.value = memo.content
  errorMessage.value = null
  await nextTick()
  const box = document.getElementById(`memo-edit-${memo.id}`) as HTMLTextAreaElement | null
  box?.focus()
  box?.setSelectionRange(box.value.length, box.value.length)
}

async function saveEdit(memo: CompanyMemo) {
  if (!writable(editDraft.value)) {
    return
  }
  saving.value = true
  errorMessage.value = null
  try {
    const updated = await memoApi.update(memo.id, editDraft.value)
    memos.value = memos.value.map((m) => (m.id === updated.id ? updated : m))
    editingId.value = null
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}

async function remove(memo: CompanyMemo) {
  if (!window.confirm('이 메모를 삭제할까요? 삭제한 메모는 되돌릴 수 없어요.')) {
    return
  }
  saving.value = true
  errorMessage.value = null
  try {
    await memoApi.remove(memo.id)
    memos.value = memos.value.filter((m) => m.id !== memo.id)
    total.value -= 1
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="section memo-section">
    <h2>내 메모</h2>
    <p class="muted small">나만 볼 수 있어요. 확인한 내용이나 조치를 적어 두세요.</p>

    <form class="field write" @submit.prevent="add">
      <label for="memo-new" class="sr-only">새 메모</label>
      <textarea
        id="memo-new"
        v-model="draft"
        rows="3"
        :maxlength="MEMO_MAX_LENGTH"
        placeholder="예: 담당 심사역과 통화, 다음 분기 실적 확인 후 한도 재검토"
        :disabled="saving"
      />
      <div class="write-foot">
        <span class="muted small count">{{ draft.trim().length }} / {{ MEMO_MAX_LENGTH }}</span>
        <button type="submit" class="btn btn-primary" :disabled="saving || !writable(draft)">
          메모 저장
        </button>
      </div>
    </form>

    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>

    <p v-if="!loading && memos.length === 0 && !errorMessage" class="muted">
      아직 적은 메모가 없어요.
    </p>
    <ul v-else class="memos">
      <li v-for="memo in memos" :key="memo.id">
        <div class="meta muted small">
          <time :datetime="memo.createdAt">{{ when(memo.createdAt) }}</time>
          <span v-if="memo.updatedAt !== memo.createdAt">· 수정됨 {{ when(memo.updatedAt) }}</span>
        </div>

        <form v-if="editingId === memo.id" class="field" @submit.prevent="saveEdit(memo)">
          <label :for="`memo-edit-${memo.id}`" class="sr-only">메모 수정</label>
          <textarea
            :id="`memo-edit-${memo.id}`"
            v-model="editDraft"
            rows="3"
            :maxlength="MEMO_MAX_LENGTH"
            :disabled="saving"
          />
          <div class="actions">
            <button
              type="submit"
              class="btn btn-primary"
              :disabled="saving || !writable(editDraft)"
            >
              수정 저장
            </button>
            <button type="button" class="btn" :disabled="saving" @click="editingId = null">
              취소
            </button>
          </div>
        </form>
        <template v-else>
          <p class="content">{{ memo.content }}</p>
          <div class="actions">
            <button type="button" class="link" :disabled="saving" @click="startEdit(memo)">
              수정
            </button>
            <button type="button" class="link danger" :disabled="saving" @click="remove(memo)">
              삭제
            </button>
          </div>
        </template>
      </li>
    </ul>

    <p v-if="loading" class="muted small">불러오는 중…</p>
    <button v-else-if="hasMore" type="button" class="btn more" @click="loadMore">
      이전 메모 더 보기 ({{ total - memos.length }})
    </button>
  </section>
</template>

<style scoped>
.memo-section {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.memo-section h2,
.memo-section p {
  margin: 0;
}

.small {
  font-size: 13px;
}

.write {
  max-width: 720px;
}

textarea {
  resize: vertical;
  line-height: 1.5;
}

.write-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.count {
  font-variant-numeric: tabular-nums;
}

.memos {
  max-width: 720px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.memos li {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) 0;
}

.memos li + li {
  border-top: 1px solid var(--color-border);
}

.meta {
  display: flex;
  gap: var(--space-1);
  font-variant-numeric: tabular-nums;
}

/* 적은 줄바꿈을 그대로 보이고, 공백 없는 긴 글자는 칸 안에서 끊는다 */
.content {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
  gap: var(--space-2);
}

.link {
  padding: 0;
  border: none;
  background: none;
  color: var(--color-text-muted);
  font-size: 13px;
  text-decoration: underline;
}

.link:hover:not(:disabled) {
  color: var(--color-text);
}

.link.danger:hover:not(:disabled) {
  color: var(--color-danger);
}

.more {
  align-self: flex-start;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}
</style>
