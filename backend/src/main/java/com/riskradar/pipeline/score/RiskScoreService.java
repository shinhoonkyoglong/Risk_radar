package com.riskradar.pipeline.score;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.event.RiskScoreCalculatedEvent;
import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.quality.QualityGate;
import com.riskradar.pipeline.score.ScoreCalculator.CorpScore;
import com.riskradar.pipeline.score.ScoreCalculator.Reason;

import lombok.extern.slf4j.Slf4j;

/**
 * 리스크 점수 (RISK_SCORE Job 2단계, F205). 합의서 2-3 risk_score·company_risk_latest, 6장, 8장.
 * <ul>
 *   <li>기준일마다 대상 기업 <b>전체</b>를 계산한다 (감쇠·만료·기간이 날짜만 지나도 바뀌므로). 상장폐지 기업은 폐지일부터 계산하지 않는다</li>
 *   <li>기준일은 달력 기준 매일. 기본값은 오늘 하루, 백필은 from~to</li>
 *   <li>기준일 하나 = 트랜잭션 하나: risk_score upsert, 그날 근거 지우고 다시 넣기, company_risk_latest 갱신(같거나 최신 기준일만)</li>
 *   <li>품질 게이트(매일 정기 실행만): 전날 대비 등급이 바뀐 기업이 15%를 넘으면 그날 점수를 저장하지 않고 HELD</li>
 *   <li>{@link RiskScoreCalculatedEvent}는 커밋 뒤, 어제·오늘 기준일에만 발행한다 (백필로 과거 등급 하락 알림이 쏟아지지 않도록)</li>
 * </ul>
 */
@Slf4j
@Service
public class RiskScoreService {

    private final ScoreDataLoader loader;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher publisher;

    public RiskScoreService(ScoreDataLoader loader, JdbcTemplate jdbc, TransactionTemplate tx,
            ApplicationEventPublisher publisher) {
        this.loader = loader;
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.tx = tx;
        this.publisher = publisher;
    }

    public JobResult calculate(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now();
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end;
        if (start.isAfter(end)) {
            throw new PipelineException("기간이 잘못됐습니다: " + start + " ~ " + end);
        }
        Map<String, ScoreInputs> inputs = loader.load(ScoreRules.priceDataFrom(start));
        if (inputs.isEmpty()) {
            throw new PipelineException("대상 기업이 없습니다. 기업 마스터(COMPANY_MASTER)를 먼저 실행하세요");
        }
        log.info("리스크 점수 {} ~ {} (대상 {}곳, 규칙 {})", start, end, inputs.size(), ScoreRules.VERSION);

        boolean scheduled = from == null && to == null;   // 백필·재계산(사람이 기간을 준 실행)은 규칙 변경 등으로 크게 바뀔 수 있어 검사 안 함
        JobResult.Builder result = new JobResult.Builder();
        Map<String, RiskGrade> prev = previousGrades(start.minusDays(1));
        int days = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            List<CorpScore> scores = new ArrayList<>();
            for (ScoreInputs in : inputs.values()) {
                if (in.delistedDate() == null || d.isBefore(in.delistedDate())) {
                    scores.add(ScoreCalculator.calculate(in, d));
                }
            }
            if (scheduled) {
                Optional<String> problem = check(d, scores, prev);
                if (problem.isPresent()) {
                    log.warn("품질 게이트 보류: {}", problem.get());
                    result.hold(problem.get());
                    break;                            // 이 날 점수는 저장하지 않고 직전 점수·요약 유지, 알림 이벤트도 없음
                }
            }
            LocalDate baseDate = d;
            int changed = tx.execute(status -> save(baseDate, scores, prev));
            result.read(scores.size()).written(scores.size());
            if (!d.isBefore(today.minusDays(1))) {
                publish(new RiskScoreCalculatedEvent(d, changed));
            }
            if (++days % 100 == 0) {
                log.info("  {} 까지 계산", d);
            }
        }
        return result.build();
    }

    /** 품질 게이트: 전날 대비 등급이 바뀐 기업이 너무 많으면 입력 데이터(주가·재무) 이상으로 본다 */
    static Optional<String> check(LocalDate d, List<CorpScore> scores, Map<String, RiskGrade> prev) {
        long compared = 0;
        long changed = 0;
        for (CorpScore s : scores) {
            RiskGrade before = prev.get(s.corpCode());
            if (before != null) {
                compared++;
                if (before != s.grade()) {
                    changed++;
                }
            }
        }
        return QualityGate.gradeSwing("점수 " + d, changed, compared);
    }

    /** @return 등급이 바뀐 기업 수. {@code prev}를 이 날 등급으로 갱신한다 */
    private int save(LocalDate d, List<CorpScore> scores, Map<String, RiskGrade> prev) {
        LocalDateTime now = LocalDateTime.now();
        List<Object[]> scoreRows = new ArrayList<>();
        List<Object[]> reasonRows = new ArrayList<>();
        List<Object[]> latestRows = new ArrayList<>();
        int changed = 0;
        for (CorpScore s : scores) {
            RiskGrade before = prev.get(s.corpCode());
            boolean gradeChanged = before != null && before != s.grade();
            if (gradeChanged) {
                changed++;
            }
            prev.put(s.corpCode(), s.grade());
            scoreRows.add(new Object[] {s.corpCode(), d, s.totalScore(), s.grade().name(), name(before), gradeChanged,
                    ScoreRules.VERSION, now});
            latestRows.add(new Object[] {s.corpCode(), d, s.totalScore(), s.grade().name(), name(before),
                    gradeChanged ? d : null, gradeChanged ? name(before) : null, now});
            for (Reason r : s.reasons()) {
                reasonRows.add(new Object[] {s.corpCode(), d, r.code().reasonType().name(), r.code().name(),
                        r.code().riskGroup().name(), r.measured(), r.threshold(), r.baseScore(), r.decayFactor(),
                        r.score(), r.applied(), r.refRceptNo(), r.refKey()});
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO risk_score (corp_code, base_date, total_score, grade, prev_grade, grade_changed, rule_version,
                    calculated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE total_score = new.total_score, grade = new.grade, prev_grade = new.prev_grade,
                    grade_changed = new.grade_changed, rule_version = new.rule_version, calculated_at = new.calculated_at
                """, scoreRows);
        if (!scores.isEmpty()) {
            named.update("DELETE FROM risk_score_reason WHERE base_date = :d AND corp_code IN (:corps)",
                    new MapSqlParameterSource("d", d).addValue("corps", scores.stream().map(CorpScore::corpCode).toList()));
        }
        jdbc.batchUpdate("""
                INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, measured_value,
                    threshold_value, base_score, decay_factor, score, applied, ref_rcept_no, ref_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, reasonRows);
        // 같거나 최신 기준일만 덮어쓴다. 등급이 바뀌지 않았으면 마지막 변경 정보는 그대로 둔다
        jdbc.batchUpdate("""
                INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade,
                    last_grade_change_date, last_grade_change_from, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE
                    last_grade_change_date = IF(new.base_date >= company_risk_latest.base_date AND new.last_grade_change_date IS NOT NULL,
                        new.last_grade_change_date, company_risk_latest.last_grade_change_date),
                    last_grade_change_from = IF(new.base_date >= company_risk_latest.base_date AND new.last_grade_change_date IS NOT NULL,
                        new.last_grade_change_from, company_risk_latest.last_grade_change_from),
                    total_score = IF(new.base_date >= company_risk_latest.base_date, new.total_score, company_risk_latest.total_score),
                    grade = IF(new.base_date >= company_risk_latest.base_date, new.grade, company_risk_latest.grade),
                    prev_grade = IF(new.base_date >= company_risk_latest.base_date, new.prev_grade, company_risk_latest.prev_grade),
                    updated_at = IF(new.base_date >= company_risk_latest.base_date, new.updated_at, company_risk_latest.updated_at),
                    base_date = GREATEST(new.base_date, company_risk_latest.base_date)
                """, latestRows);
        return changed;
    }

    /** 첫 기준일의 직전 날 등급 (없으면 최초 계산) */
    private Map<String, RiskGrade> previousGrades(LocalDate d) {
        Map<String, RiskGrade> grades = new HashMap<>();
        jdbc.query("SELECT corp_code, grade FROM risk_score WHERE base_date = ?",
                rs -> {
                    grades.put(rs.getString("corp_code"), RiskGrade.valueOf(rs.getString("grade")));
                }, d);
        return grades;
    }

    private void publish(RiskScoreCalculatedEvent event) {
        try {
            publisher.publishEvent(event);
        } catch (RuntimeException e) {
            log.warn("RiskScoreCalculatedEvent 처리 실패 ({}): {}", event.baseDate(), e.toString());
        }
    }

    private static String name(RiskGrade grade) {
        return grade == null ? null : grade.name();
    }
}
