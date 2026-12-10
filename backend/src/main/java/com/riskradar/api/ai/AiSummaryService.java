package com.riskradar.api.ai;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.riskradar.api.company.CompanyDetail;
import com.riskradar.api.company.CompanyDetailService;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * AI 리스크 요약 (F217, docs/service-design.md 5-6).
 * <p>클래스에 트랜잭션을 걸지 않는다: 데이터 조회(읽기 트랜잭션)가 끝난 뒤 Claude를 부르고, 저장은 그 뒤 따로 한다.
 */
@Service
public class AiSummaryService {

    private final CompanyDetailService detailService;
    private final AiSummaryClient client;
    private final JdbcTemplate jdbc;

    public AiSummaryService(CompanyDetailService detailService, AiSummaryClient client, JdbcTemplate jdbc) {
        this.detailService = detailService;
        this.client = client;
        this.jdbc = jdbc;
    }

    /** 지금 점수 기준일의 저장된 요약. 없으면 null (외부 호출 없음). */
    public AiSummary find(long memberId, String corpCode) {
        CompanyDetail detail = detailService.detail(memberId, corpCode);
        if (detail.company().baseDate() == null) {
            return null;
        }
        return stored(detail).orElse(null);
    }

    /** 지금 점수 기준일의 요약이 없으면 만들고, 있으면 그대로 준다. */
    public AiSummary create(long memberId, String corpCode) {
        CompanyDetail detail = detailService.detail(memberId, corpCode);
        if (detail.company().baseDate() == null) {
            throw new BusinessException(ErrorCode.AI_SUMMARY_NOT_READY);
        }
        Optional<AiSummary> existing = stored(detail);
        if (existing.isPresent()) {
            return existing.get();
        }

        AiSummaryPrompt.Input input = AiSummaryPrompt.build(detail);
        AiSummaryClient.Completion completion = client.complete(AiSummaryPrompt.SYSTEM, input.text());
        List<String> lines = AiSummaryPrompt.lines(completion.text());
        if (lines.isEmpty()) {
            throw new BusinessException(ErrorCode.AI_SUMMARY_FAILED);
        }

        // 두 사람이 동시에 만들면 먼저 저장된 것을 남긴다
        jdbc.update("""
                INSERT IGNORE INTO company_ai_summary
                    (corp_code, base_date, content, model, input_tokens, output_tokens, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, corpCode, detail.company().baseDate(), String.join("\n", lines), completion.model(),
                completion.inputTokens(), completion.outputTokens(), Timestamp.valueOf(LocalDateTime.now()));
        return stored(detail).orElseThrow(() -> new BusinessException(ErrorCode.AI_SUMMARY_FAILED));
    }

    private Optional<AiSummary> stored(CompanyDetail detail) {
        String corpCode = detail.company().corpCode();
        return jdbc.query("""
                SELECT content, model, created_at FROM company_ai_summary WHERE corp_code = ? AND base_date = ?
                """, (rs, n) -> new AiSummary(corpCode, detail.company().baseDate(),
                AiSummaryPrompt.lines(rs.getString("content")), AiSummaryPrompt.build(detail).evidence(),
                rs.getString("model"), rs.getTimestamp("created_at").toLocalDateTime()),
                corpCode, detail.company().baseDate()).stream().findFirst();
    }
}
