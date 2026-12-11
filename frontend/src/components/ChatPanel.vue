<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'

import { MAX_MESSAGE_LENGTH } from '@/api/chat'
import type { ChatScreen } from '@/api/types'
import { useChatStore } from '@/stores/chat'

/**
 * AI 질문 패널 (F218). 모든 화면 오른쪽에 떠서 화면을 보면서 물어볼 수 있다.
 * 질문할 때 지금 화면(기업 상세면 그 기업)을 같이 보내 "이 기업"처럼 물을 수 있다.
 */
const props = defineProps<{ screen: ChatScreen }>()
const emit = defineEmits<{ close: [] }>()

const chat = useChatStore()
const draft = ref('')
const log = ref<HTMLElement | null>(null)
const input = ref<HTMLTextAreaElement | null>(null)

const onCompany = computed(() => Boolean(props.screen.corpCode))
const examples = computed(() =>
  onCompany.value
    ? [
        '이 기업 등급이 왜 이렇게 나왔어?',
        '이 기업 최근 위험 공시를 정리해 줘',
        '이 기업 점수가 최근 어떻게 바뀌었어?',
      ]
    : [
        '내 담당 기업 중 점수가 가장 높은 3곳과 그 이유를 알려 줘',
        '최근 등급이 떨어진 기업을 정리해 줘',
        '주의 등급 이상인 코스닥 기업을 찾아 줘',
      ],
)

onMounted(() => {
  chat.refreshQuota()
  input.value?.focus()
})

// 새 메시지가 붙으면 맨 아래로
watch(
  () => [chat.entries.length, chat.pending],
  async () => {
    await nextTick()
    if (log.value) {
      log.value.scrollTop = log.value.scrollHeight
    }
  },
)

async function send(text = draft.value) {
  if (!text.trim() || chat.pending || text.length > MAX_MESSAGE_LENGTH) {
    return
  }
  draft.value = ''
  const sent = await chat.ask(text, props.screen)
  if (!sent && !draft.value) {
    draft.value = text // 실패하면 다시 보낼 수 있게 돌려놓는다
  }
  input.value?.focus()
}

function onKeydown(event: KeyboardEvent) {
  // 한글 조합 중 Enter는 글자 확정이므로 보내지 않는다
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    send()
  } else if (event.key === 'Escape') {
    emit('close')
  }
}

function newChat() {
  chat.reset()
  draft.value = ''
  input.value?.focus()
}
</script>

<template>
  <aside class="chat-panel" aria-labelledby="chat-panel-title">
    <header class="head">
      <h2 id="chat-panel-title">AI 질문</h2>
      <button v-if="chat.entries.length > 0" type="button" class="text-btn" @click="newChat">
        새 대화
      </button>
      <button type="button" class="close" aria-label="AI 질문 닫기" @click="emit('close')">
        ×
      </button>
    </header>

    <p class="screen muted small">
      <template v-if="onCompany">이 기업 화면을 보고 있어요. "이 기업"이라고 물어도 돼요.</template>
      <template v-else>{{ screen.page ?? '이' }} 화면을 보면서 물어보세요.</template>
      <span v-if="chat.remaining !== null"> 오늘 {{ chat.remaining }}번 남음.</span>
    </p>

    <div ref="log" class="log" aria-live="polite">
      <div v-if="chat.entries.length === 0 && !chat.pending" class="intro">
        <p class="muted">리스크 점수, 점수 근거, 재무, 위험 공시를 조회해서 답해요.</p>
        <ul class="examples">
          <li v-for="example in examples" :key="example">
            <button type="button" class="example" @click="send(example)">{{ example }}</button>
          </li>
        </ul>
      </div>

      <ol class="entries">
        <li v-for="(entry, i) in chat.entries" :key="i" :class="entry.role">
          <p class="speaker">{{ entry.role === 'user' ? '질문' : '답변' }}</p>
          <p class="content">{{ entry.content }}</p>
          <div v-if="entry.sources && entry.sources.length > 0" class="sources">
            <span class="muted small">조회한 데이터</span>
            <template v-for="source in entry.sources" :key="source.label">
              <RouterLink
                v-if="source.corpCode"
                :to="{ name: 'company-detail', params: { corpCode: source.corpCode } }"
                class="source"
                >{{ source.label }}</RouterLink
              >
              <span v-else class="source">{{ source.label }}</span>
            </template>
          </div>
        </li>
        <li v-if="chat.pending" class="assistant" role="status">
          <p class="speaker">답변</p>
          <p class="content muted">데이터를 조회하고 있어요. 20~60초쯤 걸려요.</p>
        </li>
      </ol>
    </div>

    <form class="ask" @submit.prevent="send()">
      <p v-if="chat.errorMessage" class="error-text small" role="alert">{{ chat.errorMessage }}</p>
      <label>
        <span class="visually-hidden">질문</span>
        <textarea
          ref="input"
          v-model="draft"
          rows="3"
          :maxlength="MAX_MESSAGE_LENGTH"
          placeholder="Enter 보내기, Shift+Enter 줄바꿈"
          :disabled="chat.pending"
          @keydown="onKeydown"
        ></textarea>
      </label>
      <div class="ask-foot">
        <span class="muted small">{{ draft.length }} / {{ MAX_MESSAGE_LENGTH }}</span>
        <button type="submit" class="btn btn-primary" :disabled="chat.pending || !draft.trim()">
          {{ chat.pending ? '기다리는 중…' : '보내기' }}
        </button>
      </div>
      <p class="muted tiny">
        AI가 서비스 데이터를 조회해 답한 것으로, 틀릴 수 있고 투자 권유가 아닙니다. 판단 전에 기업
        상세와 공시 원문을 확인하세요.
      </p>
    </form>
  </aside>
</template>

<style scoped>
.chat-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  border-left: 1px solid var(--color-border);
  background: var(--color-surface);
}

.chat-panel p {
  margin: 0;
}

.head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-4) var(--space-2);
  border-bottom: 2px solid var(--color-border-strong);
}

.head h2 {
  flex: 1;
  margin: 0;
  font-size: 16px;
}

.text-btn,
.close {
  border: none;
  background: none;
  color: var(--color-text-muted);
  cursor: pointer;
}

.text-btn:hover,
.close:hover {
  color: var(--color-text);
}

.close {
  width: 28px;
  height: 28px;
  font-size: 22px;
  line-height: 1;
}

.screen {
  padding: var(--space-2) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.small {
  font-size: 13px;
}

.tiny {
  font-size: 12px;
  line-height: 1.5;
}

.log {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4);
}

.examples {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: var(--space-3) 0 0;
  padding: 0;
  list-style: none;
}

.example {
  width: 100%;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  background: var(--color-surface);
  color: var(--color-primary);
  text-align: left;
  cursor: pointer;
}

.example:hover {
  border-color: var(--color-primary);
}

.entries {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  margin: 0;
  padding: 0;
  list-style: none;
}

.entries li {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

/* 질문은 옅은 바탕, 답변은 왼쪽 선 하나로 구분한다 */
.entries .user {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius);
  background: var(--color-subtle);
}

.entries .assistant {
  padding: var(--space-1) 0 var(--space-1) var(--space-3);
  border-left: 3px solid var(--color-primary);
}

.speaker {
  color: var(--color-text-faint);
  font-size: 12px;
  font-weight: 600;
}

.content {
  line-height: 1.65;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  margin-top: var(--space-1);
}

.source {
  padding: 0 var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  font-size: 13px;
  line-height: 22px;
}

.ask {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4) var(--space-4);
  border-top: 1px solid var(--color-border);
}

.ask textarea {
  box-sizing: border-box;
  width: 100%;
  padding: var(--space-2) var(--space-3);
  border: 1px solid #c9ced5;
  border-radius: var(--radius);
  resize: none;
}

.ask textarea:focus {
  border-color: var(--color-primary);
  outline: none;
  box-shadow: 0 0 0 3px var(--color-primary-soft);
}

.ask-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}
</style>
