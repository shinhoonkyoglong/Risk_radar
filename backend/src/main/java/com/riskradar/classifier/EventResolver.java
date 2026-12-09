package com.riskradar.classifier;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;

/**
 * 분류 결과를 {@code risk_event}에 반영한다 (합의서 4-3). 호출하는 쪽이 트랜잭션을 연다.
 * <ul>
 *   <li>새 이벤트: {@code ACTIVE}</li>
 *   <li>정정: 같은 기업·유형·접두어 뗀 제목, 365일 안에서 접수번호가 바로 앞인 {@code ACTIVE} 이벤트를 {@code CORRECTED}로,
 *       새 이벤트는 원 이벤트 날짜를 승계. 못 찾으면 {@code NEEDS_REVIEW}</li>
 *   <li>철회: 같은 기업·유형, 365일 안의 가장 최근 {@code ACTIVE} 이벤트를 {@code WITHDRAWN}으로 (철회 공시 자체는 행 없음).
 *       못 찾으면 철회 공시로 {@code NEEDS_REVIEW} 행</li>
 *   <li>상태를 바꿀 때 날짜는 정정·철회 공시 접수일, 바꾼 공시는 {@code status_rcept_no}에 남긴다</li>
 *   <li>{@code NEEDS_REVIEW}가 될 공시에 관리자 결정({@code event_review})이 있으면 따른다: 인정하면 {@code ACTIVE},
 *       무시하면 행을 만들지 않는다 (F214)</li>
 * </ul>
 * 같은 공시를 다시 처리해도(재분류) {@code rcept_no} 하나로 덮어쓴다. 규칙에 더 이상 안 걸리면 행을 지운다.
 */
@Component
class EventResolver {

    /** 정정·철회가 원 이벤트를 찾는 기간 (근거 L) */
    static final int LINK_DAYS = 365;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    EventResolver(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    Outcome apply(Disclosure disclosure, Classification classification, LocalDateTime now) {
        Optional<Existing> existing = find(disclosure.rceptNo());
        Outcome outcome = switch (classification) {
            case Classification.None none -> deleteOwn(existing, Outcome.SKIPPED);
            case Classification.Withdrawal w when w.ignorable() -> deleteOwn(existing, Outcome.SKIPPED);
            case Classification.Withdrawal w -> withdraw(disclosure, w.rule(), existing, now);
            case Classification.Event event -> event(disclosure, event, existing, now);
        };
        jdbc.update("UPDATE disclosure_staging SET classified_at = ? WHERE rcept_no = ?", now, disclosure.rceptNo());
        return outcome;
    }

    /** 이미 이벤트 행이 있는 접수번호 (재분류·재시도 대상 확인용) */
    Set<String> rceptNosWithEvent(List<String> rceptNos) {
        if (rceptNos.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(named.queryForList("SELECT rcept_no FROM risk_event WHERE rcept_no IN (:ids)",
                new MapSqlParameterSource("ids", rceptNos), String.class));
    }

    /** 이벤트와 상관없는 공시는 묶어서 분류 완료로 표시한다 */
    void markClassified(List<String> rceptNos, LocalDateTime now) {
        named.update("UPDATE disclosure_staging SET classified_at = :now WHERE rcept_no IN (:ids)",
                new MapSqlParameterSource("ids", rceptNos).addValue("now", now));
    }

    /** 재분류 전: 기간 안 공시가 바꿔 놓은 상태를 되돌린다. 그 공시를 다시 처리하면서 다시 적용된다 */
    int revertStatusChangesBy(LocalDate from, LocalDate to, LocalDateTime now) {
        return jdbc.update("""
                UPDATE risk_event e JOIN disclosure_staging s ON s.rcept_no = e.status_rcept_no
                SET e.status = 'ACTIVE', e.status_effective_date = NULL, e.status_rcept_no = NULL, e.updated_at = ?
                WHERE s.rcept_date BETWEEN ? AND ?
                """, now, from, to);
    }

    private Outcome withdraw(Disclosure d, ClassificationRule rule, Optional<Existing> existing, LocalDateTime now) {
        Optional<String> target = jdbc.query("""
                SELECT rcept_no FROM risk_event
                WHERE corp_code = ? AND event_type = ? AND status = 'ACTIVE' AND rcept_no < ? AND disclosed_date >= ?
                ORDER BY rcept_no DESC LIMIT 1
                """, (rs, i) -> rs.getString(1),
                d.corpCode(), rule.eventType().name(), d.rceptNo(), d.rceptDate().minusDays(LINK_DAYS))
                .stream().findFirst();
        if (target.isPresent()) {
            changeStatus(target.get(), EventStatus.WITHDRAWN, d, now);
            return deleteOwn(existing, Outcome.WITHDREW);
        }
        // 철회 공시는 이벤트로 인정할 수 없으므로 무시 결정만 따른다
        if (review(d.rceptNo()).orElse(null) == ReviewDecision.DISMISS) {
            return deleteOwn(existing, Outcome.SKIPPED);
        }
        save(d, rule, EventStatus.NEEDS_REVIEW, d.rceptDate(), null, existing, now);
        return Outcome.NEEDS_REVIEW;
    }

    private Outcome event(Disclosure d, Classification.Event event, Optional<Existing> existing, LocalDateTime now) {
        EventStatus status = EventStatus.ACTIVE;
        LocalDate eventDate = d.rceptDate();
        String origin = null;
        if (event.correction()) {
            Optional<Origin> found = findOrigin(d, event);
            if (found.isPresent()) {
                changeStatus(found.get().rceptNo(), EventStatus.CORRECTED, d, now);
                origin = found.get().rceptNo();
                eventDate = found.get().eventDate();
            } else {
                Optional<ReviewDecision> decision = review(d.rceptNo());
                if (decision.isPresent() && decision.get() == ReviewDecision.DISMISS) {
                    return deleteOwn(existing, Outcome.SKIPPED);
                }
                status = decision.isPresent() ? EventStatus.ACTIVE : EventStatus.NEEDS_REVIEW;
            }
        }
        Long newId = save(d, event.rule(), status, eventDate, origin, existing, now);
        Outcome outcome = status == EventStatus.ACTIVE ? Outcome.ACTIVE : Outcome.NEEDS_REVIEW;
        return newId != null ? outcome.withNewId(newId) : outcome;
    }

    private Optional<Origin> findOrigin(Disclosure d, Classification.Event event) {
        return jdbc.query("""
                SELECT e.rcept_no, e.event_date, s.title_normalized
                FROM risk_event e JOIN disclosure_staging s ON s.rcept_no = e.rcept_no
                WHERE e.corp_code = ? AND e.event_type = ? AND e.status = 'ACTIVE'
                  AND e.rcept_no < ? AND e.disclosed_date >= ?
                ORDER BY e.rcept_no DESC
                """, (rs, i) -> new Origin(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getString(3)),
                d.corpCode(), event.rule().eventType().name(), d.rceptNo(), d.rceptDate().minusDays(LINK_DAYS))
                .stream()
                .filter(o -> TitleText.split(o.title()).body().equals(event.body()))
                .findFirst();
    }

    /** 관리자 결정 (F214) */
    private Optional<ReviewDecision> review(String rceptNo) {
        return jdbc.queryForList("SELECT decision FROM event_review WHERE rcept_no = ?", String.class, rceptNo).stream()
                .findFirst().map(ReviewDecision::valueOf);
    }

    private void changeStatus(String rceptNo, EventStatus status, Disclosure by, LocalDateTime now) {
        jdbc.update("""
                UPDATE risk_event SET status = ?, status_effective_date = ?, status_rcept_no = ?, updated_at = ?
                WHERE rcept_no = ?
                """, status.name(), by.rceptDate(), by.rceptNo(), now, rceptNo);
    }

    /**
     * 이 공시의 이벤트 행을 저장한다. 나중 공시가 이미 {@code CORRECTED}·{@code WITHDRAWN}으로 바꿔 둔 같은 유형의 행이면
     * 그 상태는 유지한다 (재분류 기간 밖의 정정·철회).
     *
     * @return 새로 만든 행의 id (새 {@code ACTIVE} 이벤트일 때만. 알림 대상)
     */
    private Long save(Disclosure d, ClassificationRule rule, EventStatus status, LocalDate eventDate, String origin,
            Optional<Existing> existing, LocalDateTime now) {
        if (existing.isPresent()) {
            Existing old = existing.get();
            boolean keepStatus = old.eventType() == rule.eventType()
                    && (old.status() == EventStatus.CORRECTED || old.status() == EventStatus.WITHDRAWN);
            jdbc.update("""
                    UPDATE risk_event
                    SET event_type = ?, severity = ?, event_date = ?, disclosed_date = ?, origin_rcept_no = ?, rule_id = ?,
                        status = ?, status_effective_date = ?, status_rcept_no = ?, updated_at = ?
                    WHERE rcept_no = ?
                    """,
                    rule.eventType().name(), rule.severity().name(), eventDate, d.rceptDate(), origin, rule.id(),
                    keepStatus ? old.status().name() : status.name(),
                    keepStatus ? old.statusEffectiveDate() : null,
                    keepStatus ? old.statusRceptNo() : null,
                    now, d.rceptNo());
            return null;
        }
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                                            origin_rcept_no, rule_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, d.corpCode());
            ps.setString(2, d.rceptNo());
            ps.setString(3, rule.eventType().name());
            ps.setString(4, rule.severity().name());
            ps.setObject(5, eventDate);
            ps.setObject(6, d.rceptDate());
            ps.setString(7, status.name());
            ps.setString(8, origin);
            ps.setLong(9, rule.id());
            ps.setObject(10, now);
            ps.setObject(11, now);
            return ps;
        }, key);
        return status == EventStatus.ACTIVE ? key.getKey().longValue() : null;
    }

    private Outcome deleteOwn(Optional<Existing> existing, Outcome outcome) {
        existing.ifPresent(old -> jdbc.update("DELETE FROM risk_event WHERE id = ?", old.id()));
        return outcome;
    }

    private Optional<Existing> find(String rceptNo) {
        return jdbc.query("""
                SELECT id, event_type, status, status_effective_date, status_rcept_no FROM risk_event WHERE rcept_no = ?
                """, (rs, i) -> new Existing(rs.getLong(1), EventType.valueOf(rs.getString(2)),
                EventStatus.valueOf(rs.getString(3)), rs.getObject(4, LocalDate.class), rs.getString(5)), rceptNo)
                .stream().findFirst();
    }

    /** 공시 1건 처리 결과. {@code newEventId}는 새로 만든 {@code ACTIVE} 이벤트일 때만 (알림 대상) */
    record Outcome(Kind kind, Long newEventId) {

        static final Outcome ACTIVE = new Outcome(Kind.ACTIVE, null);
        static final Outcome NEEDS_REVIEW = new Outcome(Kind.NEEDS_REVIEW, null);
        static final Outcome WITHDREW = new Outcome(Kind.WITHDREW, null);
        static final Outcome SKIPPED = new Outcome(Kind.SKIPPED, null);

        Outcome withNewId(long id) {
            return new Outcome(kind, id);
        }

        enum Kind {
            /** 이벤트 저장 (ACTIVE, 또는 나중 정정·철회로 바뀐 상태 유지) */
            ACTIVE,
            /** 원 공시를 못 찾아 확인 필요 */
            NEEDS_REVIEW,
            /** 철회 공시로 원 이벤트를 무효 처리 (자기 행 없음) */
            WITHDREW,
            /** 규칙 미해당, 또는 위험 이벤트가 아닌 공시의 철회 */
            SKIPPED
        }
    }

    private record Existing(long id, EventType eventType, EventStatus status, LocalDate statusEffectiveDate,
            String statusRceptNo) {
    }

    private record Origin(String rceptNo, LocalDate eventDate, String title) {
    }
}
