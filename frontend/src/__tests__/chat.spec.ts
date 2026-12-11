import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { AxiosError, AxiosHeaders } from 'axios'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { chatApi } from '@/api/chat'
import type { ChatAnswer, ChatScreen } from '@/api/types'
import { useChatStore } from '@/stores/chat'
import ChatPanel from '@/components/ChatPanel.vue'

const ANSWER: ChatAnswer = {
  answer: '질문전자는 관심 등급(25점)입니다.',
  sources: [
    { label: '기업 검색: 질문전자', corpCode: null },
    { label: '질문전자 상세', corpCode: '00126380' },
  ],
  model: 'claude-opus-5-5',
}

function apiError(status: number, code: string, message: string) {
  const headers = new AxiosHeaders()
  return new AxiosError('fail', 'ERR_BAD_RESPONSE', { headers }, null, {
    status,
    statusText: '',
    headers,
    config: { headers },
    data: { success: false, data: null, error: { code, message } },
  })
}

function mountView(screen: ChatScreen = { page: '대시보드' }) {
  return mount(ChatPanel, {
    props: { screen },
    global: { stubs: { RouterLink: RouterLinkStub } },
  })
}

describe('AI 질문 패널', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    setActivePinia(createPinia())
    vi.spyOn(chatApi, 'quota').mockResolvedValue({ remaining: 30 })
  })

  it('지금까지의 대화를 같이 보내고 답과 조회한 데이터를 보여 준다', async () => {
    const ask = vi
      .spyOn(chatApi, 'ask')
      .mockResolvedValueOnce(ANSWER)
      .mockResolvedValueOnce({ ...ANSWER, answer: '두 번째 답', sources: [] })
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.text()).toContain('오늘 30번 남음')

    await wrapper.find('textarea').setValue('  질문전자 어때?  ')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(ask).toHaveBeenLastCalledWith([{ role: 'user', content: '질문전자 어때?' }], {
      page: '대시보드',
    })
    expect(wrapper.findAll('.entries .content').map((p) => p.text())).toEqual([
      '질문전자 어때?',
      ANSWER.answer,
    ])
    const links = wrapper.findAllComponents(RouterLinkStub)
    expect(links).toHaveLength(1)
    expect(links[0]!.props('to')).toEqual({
      name: 'company-detail',
      params: { corpCode: '00126380' },
    })
    expect(wrapper.text()).toContain('기업 검색: 질문전자')
    expect(wrapper.text()).toContain('오늘 29번 남음')
    expect((wrapper.find('textarea').element as HTMLTextAreaElement).value).toBe('')

    await wrapper.find('textarea').setValue('더 자세히')
    await wrapper.find('textarea').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(ask).toHaveBeenLastCalledWith(
      [
        { role: 'user', content: '질문전자 어때?' },
        { role: 'assistant', content: ANSWER.answer },
        { role: 'user', content: '더 자세히' },
      ],
      { page: '대시보드' },
    )
  })

  it('한글 조합 중 Enter와 Shift+Enter는 보내지 않는다', async () => {
    const ask = vi.spyOn(chatApi, 'ask').mockResolvedValue(ANSWER)
    const wrapper = mountView()
    await wrapper.find('textarea').setValue('질문')

    await wrapper.find('textarea').trigger('keydown', { key: 'Enter', isComposing: true })
    await wrapper.find('textarea').trigger('keydown', { key: 'Enter', shiftKey: true })
    await flushPromises()
    expect(ask).not.toHaveBeenCalled()
  })

  it('실패하면 오류를 보여 주고 질문을 입력칸에 돌려놓는다', async () => {
    vi.spyOn(chatApi, 'ask').mockRejectedValue(
      apiError(
        503,
        'AI_NOT_CONFIGURED',
        'AI 기능이 설정되지 않았습니다. 관리자에게 문의해 주세요.',
      ),
    )
    const wrapper = mountView()
    await wrapper.find('textarea').setValue('질문전자 어때?')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toContain('AI 기능이 설정되지 않았습니다')
    expect(wrapper.findAll('.entries li')).toHaveLength(0)
    expect((wrapper.find('textarea').element as HTMLTextAreaElement).value).toBe('질문전자 어때?')
  })

  it('예시 질문을 누르면 바로 보낸다', async () => {
    const ask = vi.spyOn(chatApi, 'ask').mockResolvedValue(ANSWER)
    const wrapper = mountView()

    await wrapper.find('.example').trigger('click')
    await flushPromises()
    expect(ask).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.examples').exists()).toBe(false)
  })

  it('기업 상세에서는 그 기업을 같이 보내고 예시도 이 기업 기준이다', async () => {
    const ask = vi.spyOn(chatApi, 'ask').mockResolvedValue(ANSWER)
    const screen = { page: '기업 상세', corpCode: '00126380' }
    const wrapper = mountView(screen)

    expect(wrapper.text()).toContain('"이 기업"이라고 물어도 돼요')
    await wrapper.find('.example').trigger('click')
    await flushPromises()
    expect(ask).toHaveBeenCalledWith(
      [{ role: 'user', content: '이 기업 등급이 왜 이렇게 나왔어?' }],
      screen,
    )
  })

  it('닫기 버튼과 Esc로 닫는다', async () => {
    const wrapper = mountView()
    await wrapper.find('.close').trigger('click')
    await wrapper.find('textarea').trigger('keydown', { key: 'Escape' })
    expect(wrapper.emitted('close')).toHaveLength(2)
  })

  it('새 대화를 누르면 기다리던 답을 버린다', async () => {
    let resolve: (value: ChatAnswer) => void = () => {}
    vi.spyOn(chatApi, 'ask').mockReturnValue(new Promise((r) => (resolve = r)))
    const chat = useChatStore()

    const pending = chat.ask('질문')
    expect(chat.pending).toBe(true)
    chat.reset()
    resolve(ANSWER)
    expect(await pending).toBe(false)
    expect(chat.entries).toEqual([])
    expect(chat.pending).toBe(false)
  })
})
