package com.riskradar.api.chat;

import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "AI 챗봇", description = "점수·재무·공시 데이터를 조회해 답하는 챗봇 (F218)")
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @Operation(summary = "질문", description = """
            지금까지의 대화를 같이 보낸다 (마지막이 이번 질문). Claude가 기업 검색·상세·점수 추이·대시보드·담당 기업을 조회해 답한다.
            키가 없으면 503 AI_NOT_CONFIGURED, 하루 한도를 넘으면 429 CHAT_LIMIT_EXCEEDED, 외부 오류는 502 AI_CHAT_FAILED.""")
    @PostMapping
    public ApiResponse<ChatAnswer> ask(@AuthenticationPrincipal AuthMember me, @RequestBody ChatRequest request) {
        return ApiResponse.ok(chatService.ask(me.id(), request));
    }

    @Operation(summary = "오늘 남은 질문 수")
    @GetMapping("/quota")
    public ApiResponse<Map<String, Integer>> quota(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(Map.of("remaining", chatService.remainingToday(me.id())));
    }
}
