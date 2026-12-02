package com.riskradar.classifier;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.riskradar.TestcontainersConfiguration;
import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;
import com.riskradar.common.event.RiskEventsClassifiedEvent;

/**
 * 분류 → risk_event 반영을 실제 MySQL로 확인한다 (합의서 4-3·4-4). 규칙은 Flyway 초기 규칙을 쓴다.
 * 다른 테스트와 DB를 같이 쓰므로 테스트마다 다른 기업코드를 쓰고, 그 기업의 행만 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class EventClassificationIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate BASE = LocalDate.of(2026, 3, 2);

    @Autowired
    EventClassificationService service;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    ApplicationEvents events;

    @Test
    void savesRiskEventsAndMarksAllClassified() {
        String corp = "T1000001";
        String risk = disclosure(corp, BASE, "횡령ㆍ배임혐의발생", false);
        String other = disclosure(corp, BASE, "분기보고서 (2026.03)", false);

        ClassificationSummary summary = service.classifyPending();

        assertThat(summary.total()).isGreaterThanOrEqualTo(2);
        assertThat(event(risk)).containsEntry("event_type", "EMBEZZLEMENT").containsEntry("severity", "HIGH")
                .containsEntry("status", "ACTIVE").containsEntry("event_date", java.sql.Date.valueOf(BASE));
        assertThat(eventsOf(corp)).hasSize(1);
        assertThat(classifiedAt(risk)).isNotNull();
        assertThat(classifiedAt(other)).isNotNull();
        // 커밋 뒤 새 ACTIVE 이벤트 id 발행 (8장)
        Long id = ((Number) event(risk).get("id")).longValue();
        assertThat(events.stream(RiskEventsClassifiedEvent.class))
                .anySatisfy(e -> assertThat(e.newEventIds()).contains(id));
    }

    @Test
    void correctionReplacesLatestSameTitleWithin365Days() {
        String corp = "T1000002";
        String tooOld = disclosure(corp, BASE.minusDays(400), "주요사항보고서(유상증자결정)", false);
        String older = disclosure(corp, BASE.minusDays(40), "주요사항보고서(유상증자결정)", false);
        String origin = disclosure(corp, BASE.minusDays(10), "주요사항보고서(유상증자결정)", false);
        String otherTitle = disclosure(corp, BASE.minusDays(5), "유상증자결정", false);
        String correction = disclosure(corp, BASE, "[기재정정]주요사항보고서(유상증자결정)", false);

        service.classifyPending();

        assertThat(event(origin)).containsEntry("status", "CORRECTED")
                .containsEntry("status_effective_date", java.sql.Date.valueOf(BASE))
                .containsEntry("status_rcept_no", correction);
        assertThat(event(correction)).containsEntry("status", "ACTIVE").containsEntry("origin_rcept_no", origin)
                .containsEntry("event_date", java.sql.Date.valueOf(BASE.minusDays(10)))   // 원 이벤트 날짜 승계
                .containsEntry("disclosed_date", java.sql.Date.valueOf(BASE));
        assertThat(List.of(tooOld, older, otherTitle)).allSatisfy(r -> assertThat(event(r)).containsEntry("status", "ACTIVE"));
    }

    @Test
    void correctionWithoutOriginNeedsReview() {
        String corp = "T1000003";
        String correction = disclosure(corp, BASE, "[기재정정]주요사항보고서(전환사채권발행결정)", false);

        ClassificationSummary summary = service.classifyPending();

        assertThat(event(correction)).containsEntry("status", "NEEDS_REVIEW").containsEntry("origin_rcept_no", null);
        assertThat(summary.needsReview()).isGreaterThanOrEqualTo(1);
        Long id = ((Number) event(correction).get("id")).longValue();
        assertThat(events.stream(RiskEventsClassifiedEvent.class)).noneSatisfy(e -> assertThat(e.newEventIds()).contains(id));
    }

    @Test
    void withdrawalInvalidatesLatestEventOfSameType() {
        String corp = "T1000004";
        String first = disclosure(corp, BASE.minusDays(30), "주요사항보고서(유상증자결정)", false);
        String second = disclosure(corp, BASE.minusDays(3), "주요사항보고서(유상증자결정)", false);
        String withdrawal = disclosure(corp, BASE, "기타주요경영사항(제3자배정 유상증자 결정 철회)", false);
        String nonRisk = disclosure(corp, BASE, "기타주요경영사항(임시주주총회 소집 철회)", false);

        service.classifyPending();

        assertThat(event(second)).containsEntry("status", "WITHDRAWN").containsEntry("status_rcept_no", withdrawal)
                .containsEntry("status_effective_date", java.sql.Date.valueOf(BASE));
        assertThat(event(first)).containsEntry("status", "ACTIVE");
        assertThat(eventRow(withdrawal)).isEmpty();   // 철회 공시 자체는 행 없음
        assertThat(eventRow(nonRisk)).isEmpty();
        assertThat(classifiedAt(nonRisk)).isNotNull();
    }

    @Test
    void withdrawalWithoutTargetNeedsReview() {
        String corp = "T1000005";
        String withdrawal = disclosure(corp, BASE, "기타주요경영사항(전환사채권발행결정(제8회차) 철회)", false);

        service.classifyPending();

        assertThat(event(withdrawal)).containsEntry("event_type", "CONVERTIBLE_BOND").containsEntry("status", "NEEDS_REVIEW");
    }

    @Test
    void reclassifyIsIdempotentAndKeepsChangesFromOutsideTheRange() {
        String corp = "T1000006";
        LocalDate day = BASE.minusDays(200);
        String origin = disclosure(corp, day, "주요사항보고서(유상증자결정)", false);
        String correction = disclosure(corp, day.plusDays(1), "[기재정정]주요사항보고서(유상증자결정)", false);
        String cb = disclosure(corp, day.plusDays(2), "주요사항보고서(전환사채권발행결정)", false);
        String cbWithdrawal = disclosure(corp, day.plusDays(20), "기타주요경영사항(전환사채권발행결정 철회)", false);
        service.classifyPending();
        List<Map<String, Object>> before = eventsOf(corp);
        events.clear();

        // 기간 안 정정은 다시 적용, 기간 밖(나중) 철회가 바꾼 상태는 유지
        service.reclassify(day, day.plusDays(2));

        assertThat(eventsOf(corp)).isEqualTo(before);
        assertThat(event(origin)).containsEntry("status", "CORRECTED").containsEntry("status_rcept_no", correction);
        assertThat(event(cb)).containsEntry("status", "WITHDRAWN").containsEntry("status_rcept_no", cbWithdrawal);
        assertThat(events.stream(RiskEventsClassifiedEvent.class)).isEmpty();   // 재분류는 알림 안 함

        // 기간 전체를 다시 해도 같다 (철회가 두 번 적용되지 않음)
        service.reclassify(day, day.plusDays(20));
        assertThat(eventsOf(corp)).isEqualTo(before);
    }

    @Test
    void reclassifyDeletesEventWhenRuleNoLongerMatches() {
        String corp = "T1000007";
        jdbc.update("""
                INSERT INTO classification_rule (name, include_keywords, filer_condition, event_type, severity, priority,
                                                 created_at, updated_at)
                VALUES ('테스트 전용', '["테스트전용위험공시"]', 'ANY', 'LAWSUIT', 'MEDIUM', 1, NOW(), NOW())
                """);
        String rcept = disclosure(corp, BASE.minusDays(300), "테스트전용위험공시", false);
        service.classifyPending();
        assertThat(event(rcept)).containsEntry("event_type", "LAWSUIT");

        jdbc.update("UPDATE classification_rule SET enabled = FALSE WHERE name = '테스트 전용'");
        service.reclassify(BASE.minusDays(300), BASE.minusDays(300));

        assertThat(eventRow(rcept)).isEmpty();
    }

    @Test
    void skipsWithoutWaitingWhileAnotherRunHoldsTheLock() throws Exception {
        String rcept = disclosure("T1000008", BASE, "횡령ㆍ배임혐의발생", false);
        try (Connection other = dataSource.getConnection()) {
            assertThat(lock(other, "SELECT GET_LOCK(?, 0)")).isEqualTo(1);
            try {
                assertThat(service.classifyPending()).isEqualTo(ClassificationSummary.empty());
                assertThat(classifiedAt(rcept)).isNull();
            } finally {
                lock(other, "SELECT RELEASE_LOCK(?)");
            }
        }
        service.classifyPending();
        assertThat(classifiedAt(rcept)).isNotNull();
    }

    // ---------- helpers ----------

    private String disclosure(String corp, LocalDate date, String title, boolean exchange) {
        String rcept = date.format(DateTimeFormatter.BASIC_ISO_DATE) + "9" + "%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                                rcept_date, collected_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, rcept, corp, title, title, exchange ? "코스닥시장본부" : "테스트회사", exchange, date, LocalDateTime.now());
        return rcept;
    }

    private List<Map<String, Object>> eventRow(String rcept) {
        return jdbc.queryForList("SELECT * FROM risk_event WHERE rcept_no = ?", rcept);
    }

    private Map<String, Object> event(String rcept) {
        List<Map<String, Object>> rows = eventRow(rcept);
        assertThat(rows).as("risk_event " + rcept).hasSize(1);
        return rows.getFirst();
    }

    private List<Map<String, Object>> eventsOf(String corp) {
        return jdbc.queryForList("""
                SELECT id, rcept_no, event_type, severity, event_date, disclosed_date, status, status_effective_date,
                       status_rcept_no, origin_rcept_no
                FROM risk_event WHERE corp_code = ? ORDER BY rcept_no
                """, corp);
    }

    private LocalDateTime classifiedAt(String rcept) {
        return jdbc.queryForObject("SELECT classified_at FROM disclosure_staging WHERE rcept_no = ?",
                LocalDateTime.class, rcept);
    }

    private static int lock(Connection connection, String sql) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, ClassificationLock.NAME);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
