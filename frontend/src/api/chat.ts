import { api } from './http'
import type { ChatAnswer, ChatMessage, ChatScreen } from './types'

/** Claude가 도구를 여러 번 부르며 답하므로 AI 요약보다도 길게 */
const ASK_TIMEOUT_MS = 120_000

/** 서버와 같은 값 (riskradar.chat.max-message-length) */
export const MAX_MESSAGE_LENGTH = 1000

export const chatApi = {
  /** 마지막 메시지가 이번 질문. 키 없음 503, 하루 한도 초과 429, 호출 실패 502 */
  ask: (messages: ChatMessage[], screen: ChatScreen = {}) =>
    api.post<ChatAnswer>('/chat', { messages, ...screen }, { timeout: ASK_TIMEOUT_MS }),
  quota: () => api.get<{ remaining: number }>('/chat/quota'),
}
