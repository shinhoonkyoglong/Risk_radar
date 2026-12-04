package com.riskradar.pipeline.backtest;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import com.riskradar.common.code.JobStatus;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.backtest.BacktestMetrics.Label;
import com.riskradar.pipeline.backtest.BacktestMetrics.Result;
import com.riskradar.pipeline.company.TargetCompanies;
import com.riskradar.pipeline.score.ScoreCalculator;
import com.riskradar.pipeline.score.ScoreCalculator.CorpScore;
import com.riskradar.pipeline.score.ScoreDataLoader;
import com.riskradar.pipeline.score.ScoreInputs;
import com.riskradar.pipeline.score.ScoreRules;

import lombok.extern.slf4j.Slf4j;

/**
 * 백테스트 (BACKTEST Job, F213). 서비스 점수와 같은 {@link ScoreCalculator}로 과거 기준일 점수를 다시 계산해
 * {@code backtest_score}에 저장하고(서비스 risk_score는 건드리지 않음, 6-4), 탐지율·오경보율·평균 선행 일수를 {@code backtest_run}에 남긴다.
 * <ul>
 *   <li>기준일은 매주 ({@value #STEP_DAYS}일 간격). 기본 기간: 2020-07-01 ~ 오늘 (주가가 2020-01부터라 3개월 하락률이 7월부터 의미 있음)</li>
 *   <li>지표는 "주의(CAUTION) 이상"을 경보로 본다. 메시지에는 "관심(WATCH) 이상" 기준도 같이 남긴다</li>
 *   <li>한계: 정상 기업은 "기간 내내 상장, 위험 신호 없음"으로 골랐으므로 오경보율은 실제보다 낮게 나온다 (생존 편향, 13장)</li>
 * </ul>
 */
@Slf4j
@Service
public class BacktestService {

    static final int STEP_DAYS = 7;
    static final LocalDate DEFAULT_FROM = LocalDate.of(2020, 7, 1);

    private final ScoreDataLoader loader;
    private final TargetCompanies targetCompanies;
    private final JdbcTemplate jdbc;

    public BacktestService(ScoreDataLoader loader, TargetCompanies targetCompanies, JdbcTemplate jdbc) {
        this.loader = loader;
        this.targetCompanies = targetCompanies;
        this.jdbc = jdbc;
    }

    public JobResult run(LocalDate from, LocalDate to) {
        LocalDate start = from != null ? from : DEFAULT_FROM;
        LocalDate end = to != null ? to : LocalDate.now();
        if (start.isAfter(end)) {
            throw new PipelineException("기간이 잘못됐습니다: " + start + " ~ " + end);
        }
        Map<String, ScoreInputs> inputs = loader.load(ScoreRules.priceDataFrom(start));
        if (inputs.isEmpty()) {
            throw new PipelineException("대상 기업이 없습니다. 기업 마스터(COMPANY_MASTER)를 먼저 실행하세요");
        }
        long runId = createRun(start, end);
        log.info("백테스트 #{} {} ~ {} 매주 (대상 {}곳, 규칙 {})", runId, start, end, inputs.size(), ScoreRules.VERSION);
        try {
            Map<String, NavigableMap<LocalDate, RiskGrade>> grades = new HashMap<>();
            long rows = 0;
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(STEP_DAYS)) {
                List<Object[]> batch = new ArrayList<>();
                for (ScoreInputs in : inputs.values()) {
                    if (in.delistedDate() != null && !d.isBefore(in.delistedDate())) {
                        continue;
                    }
                    CorpScore s = ScoreCalculator.calculate(in, d);
                    grades.computeIfAbsent(s.corpCode(), k -> new TreeMap<>()).put(d, s.grade());
                    batch.add(new Object[] {runId, s.corpCode(), d, s.totalScore(), s.grade().name()});
                }
                jdbc.batchUpdate("INSERT INTO backtest_score (run_id, corp_code, base_date, total_score, grade) "
                        + "VALUES (?, ?, ?, ?, ?)", batch);
                rows += batch.size();
            }

            List<Label> labels = BacktestMetrics.labels(targetCompanies.load());
            Result caution = BacktestMetrics.evaluate(labels, grades, start, end, RiskGrade.CAUTION);
            Result watch = BacktestMetrics.evaluate(labels, grades, start, end, RiskGrade.WATCH);
            jdbc.update("""
                    UPDATE backtest_run SET status = ?, detection_rate = ?, false_alarm_rate = ?, avg_lead_days = ?
                    WHERE id = ?""",
                    JobStatus.SUCCESS.name(), caution.detectionRate(), caution.falseAlarmRate(), caution.avgLeadDays(), runId);
            log.info("백테스트 #{} {}", runId, caution.summary());
            log.info("백테스트 #{} {}", runId, watch.summary());
            log.info("백테스트 #{} 놓친 부실 기업({} 기준): {}", runId, caution.threshold(), caution.missed());

            JobResult.Builder result = new JobResult.Builder().read(inputs.size()).written(rows);
            result.warn("#" + runId + " " + caution.summary());
            result.warn(watch.summary());
            return result.build();
        } catch (RuntimeException e) {
            jdbc.update("UPDATE backtest_run SET status = ? WHERE id = ?", JobStatus.FAILED.name(), runId);
            throw e;
        }
    }

    private long createRun(LocalDate from, LocalDate to) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO backtest_run (rule_version, from_date, to_date, status, created_at)
                    VALUES (?, ?, ?, ?, ?)""", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, ScoreRules.VERSION);
            ps.setObject(2, from);
            ps.setObject(3, to);
            ps.setString(4, JobStatus.RUNNING.name());
            ps.setObject(5, LocalDateTime.now());
            return ps;
        }, key);
        return key.getKey().longValue();
    }
}
