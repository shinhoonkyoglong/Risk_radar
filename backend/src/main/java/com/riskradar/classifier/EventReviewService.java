package com.riskradar.classifier;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.PageResponse;

/**
 * 확인 필요({@code NEEDS_REVIEW}) 이벤트 검수 (F214, 합의서 4-3·9장).
 * <ul>
 *   <li>정정 공시인데 원 공시를 못 찾았거나, 철회 공시인데 철회할 이벤트를 못 찾은 경우</li>
 *   <li>결정은 {@code event_review}에 남겨 재분류 뒤에도 유지된다 ({@link EventResolver})</li>
 *   <li>분류기와 겹치지 않도록 분류 락을 잡고 처리한다. 분류 중이면 409</li>
 * </ul>
 */
@Service
public class EventReviewService {

    static final int MAX_SIZE = 100;

    private final JdbcTemplate jdbc;
    private final ClassificationLock lock;
    private final TransactionTemplate tx;

    public EventReviewService(JdbcTemplate jdbc, ClassificationLock lock, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.lock = lock;
        this.tx = tx;
    }

    /** 최근 공시부터 */
    public PageResponse<ReviewItem> list(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "page는 0 이상, size는 1~" + MAX_SIZE + "입니다.");
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM risk_event WHERE status = 'NEEDS_REVIEW'", Long.class);
        List<ReviewItem> content = jdbc.query("""
                SELECT e.rcept_no, e.corp_code, c.corp_name, e.event_type, e.severity, e.disclosed_date,
                       s.report_name, s.title_normalized, s.is_exchange
                FROM risk_event e
                LEFT JOIN company c ON c.corp_code = e.corp_code
                LEFT JOIN disclosure_staging s ON s.rcept_no = e.rcept_no
                WHERE e.status = 'NEEDS_REVIEW'
                ORDER BY e.disclosed_date DESC, e.rcept_no DESC
                LIMIT ? OFFSET ?
                """, (rs, i) -> new ReviewItem(rs.getString("rcept_no"), rs.getString("corp_code"),
                rs.getString("corp_name"), EventType.valueOf(rs.getString("event_type")),
                Severity.valueOf(rs.getString("severity")), rs.getObject("disclosed_date", LocalDate.class),
                rs.getString("report_name"),
                withdrawal(rs.getString("title_normalized"), rs.getBoolean("is_exchange")) ? Kind.WITHDRAWAL
                        : Kind.CORRECTION), size, (long) page * size);
        return new PageResponse<>(content, page, size, total == null ? 0 : total);
    }

    /**
     * @throws BusinessException 확인 필요 상태가 아니면 404, 철회 공시를 인정하려 하면 400, 분류 중이면 409
     */
    public void decide(String rceptNo, ReviewDecision decision, long adminId) {
        if (decision == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "결정을 골라 주세요.");
        }
        lock.tryRun(() -> tx.execute(status -> {
            apply(rceptNo, decision, adminId);
            return true;
        })).orElseThrow(() -> new BusinessException(ErrorCode.CLASSIFICATION_RUNNING));
    }

    private void apply(String rceptNo, ReviewDecision decision, long adminId) {
        List<Boolean> found = jdbc.query("""
                SELECT s.title_normalized, s.is_exchange
                FROM risk_event e LEFT JOIN disclosure_staging s ON s.rcept_no = e.rcept_no
                WHERE e.rcept_no = ? AND e.status = 'NEEDS_REVIEW'
                FOR UPDATE
                """, (rs, i) -> withdrawal(rs.getString(1), rs.getBoolean(2)), rceptNo);
        if (found.isEmpty()) {
            throw new BusinessException(ErrorCode.REVIEW_EVENT_NOT_FOUND);
        }
        if (decision == ReviewDecision.ACTIVATE && found.get(0)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "철회 공시는 이벤트로 인정할 수 없습니다. 무시만 할 수 있습니다.");
        }
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("""
                INSERT INTO event_review (rcept_no, decision, reviewed_by, reviewed_at) VALUES (?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE decision = new.decision, reviewed_by = new.reviewed_by,
                    reviewed_at = new.reviewed_at
                """, rceptNo, decision.name(), adminId, now);
        if (decision == ReviewDecision.ACTIVATE) {
            jdbc.update("UPDATE risk_event SET status = 'ACTIVE', updated_at = ? WHERE rcept_no = ?", now, rceptNo);
        } else {
            jdbc.update("DELETE FROM risk_event WHERE rcept_no = ?", rceptNo);
        }
    }

    /** 분류기와 같은 기준: 회사 공시이고 제목에 "철회" (4-3) */
    private static boolean withdrawal(String title, boolean exchange) {
        return !exchange && title != null && TitleText.split(title).body().contains(EventClassifier.WITHDRAWAL_WORD);
    }

    /** 확인이 필요한 이유 */
    public enum Kind {
        /** 정정 공시인데 원 공시를 못 찾음 */
        CORRECTION,
        /** 철회 공시인데 철회할 이벤트를 못 찾음 */
        WITHDRAWAL
    }

    /** @param title 공시 원본 제목 */
    public record ReviewItem(String rceptNo, String corpCode, String corpName, EventType eventType, Severity severity,
            LocalDate disclosedDate, String title, Kind kind) {
    }
}
