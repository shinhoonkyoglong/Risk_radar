import { ref } from 'vue'
import { defineStore } from 'pinia'

import { chatApi } from '@/api/chat'
import { toApiError } from '@/api/http'
import type { ChatMessage, ChatScreen, ChatSource } from '@/api/types'

export interface ChatEntry extends ChatMessage {
  sources?: ChatSource[]
}

/**
 * AI 챗봇 대화 (F218). 모든 화면 오른쪽에 뜨는 패널(ChatPanel)이 쓴다.
 * 화면을 옮겨도 이어지도록 스토어에 두고, 로그아웃(AppLayout 해제) 때 지운다.
 * 새로고침하면 사라진다 (서버는 대화를 이어 두지 않음).
 */
export const useChatStore = defineStore('chat', () => {
  const open = ref(false)
  const entries = ref<ChatEntry[]>([])
  const pending = ref(false)
  const errorMessage = ref<string | null>(null)
  const remaining = ref<number | null>(null)
  let generation = 0

  async function refreshQuota() {
    const current = generation
    try {
      const { remaining: left } = await chatApi.quota()
      if (current === generation) {
        remaining.value = left
      }
    } catch {
      // 남은 횟수는 보조 정보라 실패해도 질문은 할 수 있다
    }
  }

  /** @returns 보냈으면 true. 실패하면 질문을 대화에서 빼고 false (입력칸에 남겨 다시 보내게) */
  async function ask(question: string, screen: ChatScreen = {}): Promise<boolean> {
    const text = question.trim()
    if (!text || pending.value) {
      return false
    }
    const current = generation
    errorMessage.value = null
    entries.value.push({ role: 'user', content: text })
    pending.value = true
    try {
      const messages = entries.value.map(({ role, content }) => ({ role, content }))
      const answer = await chatApi.ask(messages, screen)
      if (current !== generation) {
        return false
      }
      entries.value.push({ role: 'assistant', content: answer.answer, sources: answer.sources })
      if (remaining.value !== null) {
        remaining.value = Math.max(0, remaining.value - 1)
      }
      return true
    } catch (error) {
      if (current === generation) {
        entries.value.pop()
        errorMessage.value = toApiError(error).message
      }
      return false
    } finally {
      if (current === generation) {
        pending.value = false
      }
    }
  }

  /** 새 대화. 기다리던 응답은 버린다 */
  function reset() {
    generation++
    entries.value = []
    pending.value = false
    errorMessage.value = null
  }

  function clear() {
    reset()
    open.value = false
    remaining.value = null
  }

  return { open, entries, pending, errorMessage, remaining, refreshQuota, ask, reset, clear }
})
