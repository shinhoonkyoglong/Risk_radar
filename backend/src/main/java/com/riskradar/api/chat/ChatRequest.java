package com.riskradar.api.chat;

import java.util.List;

/**
 * 챗봇 질문. 대화는 서버에 이어 두지 않고 화면이 지금까지의 대화를 같이 보낸다.
 *
 * @param messages 오래된 것부터. 마지막은 이번 질문({@code role=user})
 * @param page     회원이 지금 보고 있는 화면 이름 (예: "기업 상세"). 없으면 null
 * @param corpCode 기업 상세 화면이면 그 기업의 고유번호. "이 기업"을 알아듣게 한다. 없으면 null
 */
public record ChatRequest(List<ChatModel.Message> messages, String page, String corpCode) {
}
