package com.riskradar.pipeline.score;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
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
 *   <li>품질 게이트(매일 정기 실행만): 직전 계산 대비 등급이 바뀐 기업이 15%를 넘으면 그날 점수를 저장하지 않고 HELD.
 *       직전 정기 실행도 HELD였으면 실제 변화로 보고 반영한다 (같은 결과가 이틀 이어지면 데이터 오류보다 실제 변화일 가능성이 큼,
 *       보고서 제출 마감일처럼 등급이 한꺼번에 바뀌는 날). 바로 반영하려면 from을 주어 수동 실행하거나
 *       {@code --riskradar.quality.force=true}</li>
 *   <li>규칙 버전이 바뀌면 이전 버전 행과는 비교하지 않는다 (v1 등급과 v2 등급을 비교해 생기는 가짜 등급 하락 알림·HELD 방지)</li>
 *   <li>{@link RiskScoreCalculatedEvent}는 커밋 뒤, 어제·오늘 기준일에만 발행한다 (백필로 과거 등급 하락 알림이 쏟아지지 않도록)</li>
 *   <li>prev_grade는 기업별 "직전 base_date 행"의 등급 (계산을 하루 거른 날이 있어도 등급 변동을 놓치지 않도록)</li>
 *   <li>끝나면 계산 구간 바로 다음 행의 prev_grade를 맞추고, company_risk_latest의 마지막 등급 변동을 risk_score에서 다시 채운다</li>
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
    private final boolean forceQuality;

    public RiskScoreService(ScoreDataLoader loader, JdbcTemplate jdbc, TransactionTemplate tx,
            ApplicationEventPublisher publisher, @Value("${riskradar.quality.force:false}") boolean forceQuality) {
        this.loader = loader;
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.tx = tx;
        this.publisher = publisher;
        this.forceQuality = forceQuality;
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
        Map<String, RiskGrade> prev = previousGrades(start);
        boolean confirmHeld = scheduled && lastRunWasHeld();
        int days = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            List<CorpScore> scores = new ArrayList<>();
            for (ScoreInputs in : inputs.values()) {
                if (in.delistedDate() == null || d.isBefore(in.delistedDate())) {
                    scores.add(ScoreCalculator.calculate(in, d));
                }
            }
            if (scheduled) {
                List<String> passed = new ArrayList<>();
                Optional<String> hold = gate(d, check(d, scores, prev), confirmHeld, forceQuality, passed);
                passed.forEach(w -> {
                    log.warn("품질 게이트 통과: {}", w);
                    result.warn(w);
                });
                if (hold.isPresent()) {
                    log.warn("품질 게이트 보류: {}", hold.get());
                    result.hold(hold.get());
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
        tx.executeWithoutResult(status -> {
            fixNextRows(end, prev);
            refreshLatestChanges();
        });
        return result.build();
    }

    /**
     * 보류할지 결정. 직전 정기 실행도 보류였거나 강제 반영이면 통과시키고 {@code passed}에 경고를 남긴다.
     *
     * @return 보류 사유 (반영하면 empty)
     */
    static Optional<String> gate(LocalDate d, Optional<String> problem, boolean lastRunHeld, boolean force,
            List<String> passed) {
        if (problem.isEmpty()) {
            return Optional.empty();
        }
        if (force || lastRunHeld) {
            passed.add(problem.get() + ", " + (force ? "강제 반영(riskradar.quality.force)"
                    : "직전 정기 실행도 보류 → 실제 변화로 보고 반영"));
            return Optional.empty();
        }
        return Optional.of(problem.get() + ". 다음 정기 실행에서도 같으면 반영, 바로 반영하려면 --riskradar.job.from=" + d
                + " 또는 --riskradar.quality.force=true");
    }

    /** 품질 게이트: 직전 계산 대비 등급이 바뀐 기업이 너무 많으면 입력 데이터(주가·재무) 이상으로 본다 */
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
        // 같거나 최신 기준일만 덮어쓴다. 마지막 등급 변동(last_grade_change_*)은 끝나고 risk_score에서 다시 채운다
        jdbc.batchUpdate("""
                INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade,
                    last_grade_change_date, last_grade_change_from, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE
                    total_score = IF(new.base_date >= company_risk_latest.base_date, new.total_score, company_risk_latest.total_score),
                    grade = IF(new.base_date >= company_risk_latest.base_date, new.grade, company_risk_latest.grade),
                    prev_grade = IF(new.base_date >= company_risk_latest.base_date, new.prev_grade, company_risk_latest.prev_grade),
                    updated_at = IF(new.base_date >= company_risk_latest.base_date, new.updated_at, company_risk_latest.updated_at),
                    base_date = GREATEST(new.base_date, company_risk_latest.base_date)
                """, latestRows);
        return changed;
    }

    /**
     * 기업별로 첫 기준일 전 가장 최근 행의 등급 (없으면 최초 계산). 하루 거른 날이 있어도 직전 계산과 비교한다.
     * 같은 규칙 버전의 행만 본다 (규칙이 바뀐 첫날은 등급 변동 없음으로 기록)
     */
    private Map<String, RiskGrade> previousGrades(LocalDate start) {
        Map<String, RiskGrade> grades = new HashMap<>();
        jdbc.query("""
                SELECT r.corp_code, r.grade
                FROM risk_score r
                JOIN (SELECT corp_code, MAX(base_date) AS d FROM risk_score WHERE base_date < ? AND rule_version = ?
                      GROUP BY corp_code) p
                  ON p.corp_code = r.corp_code AND p.d = r.base_date
                """, rs -> {
                    grades.put(rs.getString("corp_code"), RiskGrade.valueOf(rs.getString("grade")));
                }, start, ScoreRules.VERSION);
        return grades;
    }

    /** 이번 실행 전, 마지막으로 끝난 점수 Job이 품질 게이트 보류였나 */
    private boolean lastRunWasHeld() {
        List<String> last = jdbc.queryForList("""
                SELECT status FROM batch_job_log WHERE job_name = 'RISK_SCORE' AND status <> 'RUNNING'
                ORDER BY id DESC LIMIT 1""", String.class);
        return !last.isEmpty() && "HELD".equals(last.get(0));
    }

    /** 과거 구간을 다시 계산했으면 바로 다음 행의 prev_grade·grade_changed가 바뀐 등급을 보도록 맞춘다 */
    private void fixNextRows(LocalDate end, Map<String, RiskGrade> lastGrades) {
        List<Object[]> rows = new ArrayList<>();
        jdbc.query("""
                SELECT r.corp_code, r.base_date, r.grade
                FROM risk_score r
                JOIN (SELECT corp_code, MIN(base_date) AS d FROM risk_score WHERE base_date > ? GROUP BY corp_code) n
                  ON n.corp_code = r.corp_code AND n.d = r.base_date
                WHERE r.rule_version = ?
                """, rs -> {
                    RiskGrade before = lastGrades.get(rs.getString("corp_code"));
                    if (before != null) {
                        boolean changed = !before.name().equals(rs.getString("grade"));
                        rows.add(new Object[] {before.name(), changed, rs.getString("corp_code"),
                                rs.getObject("base_date", LocalDate.class)});
                    }
                }, end, ScoreRules.VERSION);
        jdbc.batchUpdate("UPDATE risk_score SET prev_grade = ?, grade_changed = ? WHERE corp_code = ? AND base_date = ?", rows);
    }

    /**
     * 최신 요약의 prev_grade와 마지막 등급 변동을 risk_score에서 다시 채운다.
     * 백필 순서나 같은 날 재계산과 관계없이 "기업별 마지막 grade_changed 행"과 같아진다
     */
    private void refreshLatestChanges() {
        jdbc.update("""
                UPDATE company_risk_latest l
                JOIN risk_score cur ON cur.corp_code = l.corp_code AND cur.base_date = l.base_date
                LEFT JOIN (
                    SELECT r.corp_code, r.base_date, r.prev_grade
                    FROM risk_score r
                    JOIN (SELECT corp_code, MAX(base_date) AS d FROM risk_score WHERE grade_changed GROUP BY corp_code) m
                      ON m.corp_code = r.corp_code AND m.d = r.base_date
                ) c ON c.corp_code = l.corp_code
                SET l.prev_grade = cur.prev_grade,
                    l.last_grade_change_date = c.base_date,
                    l.last_grade_change_from = c.prev_grade
                """);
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
