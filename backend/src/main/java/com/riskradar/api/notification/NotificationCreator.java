package com.riskradar.api.notification;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.RiskGrade;

/**
 * 담당자별 알림 만들기 (합의서 8장).
 * <ul>
 *   <li>여러 번 불러도 같은 근거로는 한 번만 생긴다 ({@code uk_notification})</li>
 *   <li>담당 기업으로 추가하기 전의 일은 알리지 않는다</li>
 *   <li>알림 설정 행이 없는 회원은 {@link NotificationSetting#DEFAULT}로 본다</li>
 *   <li>발행 쪽(Tasklet Step) 트랜잭션에 합쳐지지 않도록 {@code REQUIRES_NEW}</li>
 * </ul>
 */
@Service
public class NotificationCreator {

    /** 공시일이 이보다 오래된 이벤트는 알리지 않는다 (백필·재분류로 과거 알림이 쏟아지지 않도록) */
    static final int EVENT_DAYS = 3;

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationCreator(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 기준일에 등급이 하락한 기업의 담당자에게 {@code GRADE_DOWN} */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createGradeDown(LocalDate baseDate) {
        List<GradeChange> changes = jdbc.query("""
                SELECT r.corp_code, c.corp_name, r.prev_grade, r.grade
                FROM risk_score r JOIN company c ON c.corp_code = r.corp_code
                WHERE r.base_date = :baseDate AND r.grade_changed = TRUE AND r.prev_grade IS NOT NULL
                """, new MapSqlParameterSource("baseDate", baseDate),
                (rs, i) -> new GradeChange(rs.getString("corp_code"), rs.getString("corp_name"),
                        RiskGrade.valueOf(rs.getString("prev_grade")), RiskGrade.valueOf(rs.getString("grade"))));
        for (GradeChange change : changes) {
            if (!change.after().isWorseThan(change.before())) {
                continue;
            }
            jdbc.update("""
                    INSERT INTO notification (member_id, type, corp_code, ref_key, title, created_at)
                    SELECT p.member_id, 'GRADE_DOWN', p.corp_code, :refKey, :title, :now
                    FROM member_portfolio p
                    LEFT JOIN notification_setting s ON s.member_id = p.member_id
                    WHERE p.corp_code = :corpCode AND p.created_at < :nextDay
                      AND COALESCE(s.grade_down_enabled, :defaultEnabled)
                    ON DUPLICATE KEY UPDATE id = notification.id
                    """, new MapSqlParameterSource("corpCode", change.corpCode())
                    .addValue("refKey", baseDate.toString())
                    .addValue("title", "%s 등급 하락: %s → %s".formatted(change.corpName(), change.before().label(),
                            change.after().label()))
                    .addValue("nextDay", baseDate.plusDays(1).atStartOfDay())
                    .addValue("defaultEnabled", NotificationSetting.DEFAULT.gradeDownEnabled())
                    .addValue("now", LocalDateTime.now()));
        }
    }

    /** 새로 분류된 이벤트의 담당자에게 {@code RISK_EVENT} */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createRiskEvents(Collection<Long> eventIds) {
        if (!eventIds.isEmpty()) {
            createRiskEvents(" AND e.id IN (:ids)", new MapSqlParameterSource("ids", eventIds));
        }
    }

    /** 유실 복구: 최근 이벤트 전체를 한 번 더 훑는다. 이미 보낸 알림은 다시 생기지 않는다 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createMissedRiskEvents() {
        createRiskEvents("", new MapSqlParameterSource());
    }

    private void createRiskEvents(String condition, MapSqlParameterSource params) {
        List<Event> events = jdbc.query("""
                SELECT e.id, c.corp_name, e.event_type
                FROM risk_event e JOIN company c ON c.corp_code = e.corp_code
                WHERE e.status = 'ACTIVE' AND e.severity IN ('CRITICAL', 'HIGH') AND e.origin_rcept_no IS NULL
                  AND e.disclosed_date >= :since
                """ + condition + " ORDER BY e.rcept_no",
                params.addValue("since", LocalDate.now().minusDays(EVENT_DAYS)),
                (rs, i) -> new Event(rs.getLong("id"), rs.getString("corp_name"),
                        EventType.valueOf(rs.getString("event_type"))));
        for (Event event : events) {
            // HIGH는 설정을 켠 뒤에 생긴 이벤트만 (켜자마자 지난 이벤트 알림이 오지 않도록)
            jdbc.update("""
                    INSERT INTO notification (member_id, type, corp_code, ref_key, title, created_at)
                    SELECT p.member_id, 'RISK_EVENT', e.corp_code, e.rcept_no, :title, :now
                    FROM risk_event e
                    JOIN member_portfolio p ON p.corp_code = e.corp_code AND p.created_at <= e.created_at
                    LEFT JOIN notification_setting s ON s.member_id = p.member_id
                    WHERE e.id = :id
                      AND (e.severity = 'CRITICAL' OR (s.high_event_enabled AND s.updated_at <= e.created_at))
                    ON DUPLICATE KEY UPDATE id = notification.id
                    """, new MapSqlParameterSource("id", event.id())
                    .addValue("title", "%s 위험 이벤트: %s".formatted(event.corpName(), event.type().label()))
                    .addValue("now", LocalDateTime.now()));
        }
    }

    private record GradeChange(String corpCode, String corpName, RiskGrade before, RiskGrade after) {
    }

    private record Event(long id, String corpName, EventType type) {
    }
}
