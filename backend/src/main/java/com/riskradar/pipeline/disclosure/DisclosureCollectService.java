package com.riskradar.pipeline.disclosure;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.client.DartClient;
import com.riskradar.pipeline.client.DartClient.DartApiException;
import com.riskradar.pipeline.client.DartClient.Disclosure;
import com.riskradar.pipeline.client.DartClient.DisclosurePage;

import lombok.extern.slf4j.Slf4j;

/**
 * 공시 수집 (DISCLOSURE_COLLECT Job 1단계, F201). DART 공시검색 결과 중 대상 기업({@code is_target}) 것만
 * {@code disclosure_staging}에 저장한다. 분류는 다음 Step에서 따로 한다 (합의서 4-4).
 * <ul>
 *   <li>기간 기본값: 마지막 접수일 하루 전 ~ 오늘. 같은 날 늦게 올라온 공시를 놓치지 않도록 겹쳐서 다시 받는다</li>
 *   <li>짧은 기간({@value #MARKET_WIDE_MAX_DAYS}일 이하)은 <b>시장 전체</b>를 한 번에 받아 거른다 (하루 수십 번 호출).
 *       긴 기간(백필, 예: 2019-01-01부터)은 <b>기업별</b>로 받는다 (시장 전체는 3개월 제한이 있고 호출 수가 훨씬 많음)</li>
 *   <li>거래소 공시(제출인 유가증권·코스닥·코넥스시장본부)도 같은 목록에 들어온다. {@code is_exchange}로 구분 (근거 E)</li>
 *   <li>자연 키 {@code rcept_no} upsert. 이미 있는 공시의 {@code classified_at}은 건드리지 않는다 (분류기 소유)</li>
 * </ul>
 */
@Slf4j
@Service
public class DisclosureCollectService {

    /** 이 일수 이하면 시장 전체 조회, 넘으면 기업별 조회 */
    static final int MARKET_WIDE_MAX_DAYS = 7;
    /** 처음 실행할 때(저장된 공시가 없을 때) 거슬러 올라갈 기간 */
    static final int FIRST_RUN_DAYS = 14;
    static final Set<String> EXCHANGE_FILERS = Set.of("유가증권시장본부", "코스닥시장본부", "코넥스시장본부");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final int TITLE_MAX = 300;
    private static final int FILER_MAX = 100;

    private final DartClient dart;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public DisclosureCollectService(DartClient dart, JdbcTemplate jdbc) {
        this.dart = dart;
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /** from·to가 null이면 기본 기간 */
    public JobResult collect(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : defaultStart(end);
        if (start.isAfter(end)) {
            throw new PipelineException("기간이 잘못됐습니다: " + start + " ~ " + end);
        }
        Map<String, LocalDate> targets = targets();
        if (targets.isEmpty()) {
            throw new PipelineException("대상 기업이 없습니다. 기업 마스터(COMPANY_MASTER)를 먼저 실행하세요");
        }

        JobResult.Builder result = new JobResult.Builder();
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days <= MARKET_WIDE_MAX_DAYS) {
            log.info("공시 수집 {} ~ {} 시장 전체 (대상 {}곳)", start, end, targets.size());
            collectPages(null, start, end, targets.keySet(), result);
        } else {
            log.info("공시 수집 {} ~ {} 기업별 (대상 {}곳)", start, end, targets.size());
            int done = 0;
            for (Map.Entry<String, LocalDate> target : targets.entrySet()) {
                LocalDate delisted = target.getValue();
                if (delisted != null && delisted.isBefore(start)) {
                    continue;                     // 기간 전에 이미 상장폐지
                }
                try {
                    collectPages(target.getKey(), start, end, targets.keySet(), result);
                } catch (DartApiException e) {
                    if (e.fatal()) {
                        throw e;
                    }
                    log.warn("공시 수집 실패 {}: {}", target.getKey(), e.getMessage());
                    result.failed(target.getKey() + " " + e.getMessage());
                }
                if (++done % 50 == 0) {
                    log.info("  기업별 공시 수집 {}/{}", done, targets.size());
                }
            }
        }
        return result.build();
    }

    private void collectPages(String corpCode, LocalDate start, LocalDate end, Set<String> targetCodes,
            JobResult.Builder result) {
        int pageNo = 1;
        DisclosurePage page;
        do {
            page = dart.disclosures(corpCode, start, end, pageNo++);
            List<Disclosure> mine = page.items().stream()
                    .filter(d -> targetCodes.contains(d.corpCode()))
                    .toList();
            result.read(mine.size()).written(save(mine));
        } while (page.hasNext());
    }

    private LocalDate defaultStart(LocalDate end) {
        LocalDate last = jdbc.queryForObject("SELECT MAX(rcept_date) FROM disclosure_staging", LocalDate.class);
        if (last == null || last.isAfter(end)) {
            return end.minusDays(FIRST_RUN_DAYS);
        }
        return last.minusDays(1);
    }

    /** corp_code → 상장폐지일 (상장 중이면 null) */
    private Map<String, LocalDate> targets() {
        Map<String, LocalDate> targets = new HashMap<>();
        jdbc.query("SELECT corp_code, delisted_date FROM company WHERE is_target", rs -> {
            targets.put(rs.getString("corp_code"), rs.getObject("delisted_date", LocalDate.class));
        });
        return targets;
    }

    /** @return 새로 들어간 공시 수 */
    private int save(List<Disclosure> disclosures) {
        if (disclosures.isEmpty()) {
            return 0;
        }
        Set<String> existing = new HashSet<>(named.queryForList(
                "SELECT rcept_no FROM disclosure_staging WHERE rcept_no IN (:ids)",
                new MapSqlParameterSource("ids", disclosures.stream().map(Disclosure::rceptNo).toList()),
                String.class));
        LocalDateTime now = LocalDateTime.now();
        List<Object[]> rows = new ArrayList<>();
        for (Disclosure d : disclosures) {
            rows.add(toRow(d, now));
        }
        jdbc.batchUpdate("""
                INSERT INTO disclosure_staging
                    (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange, rcept_date, collected_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE report_name = new.report_name, title_normalized = new.title_normalized,
                    filer_name = new.filer_name, is_exchange = new.is_exchange
                """, rows);
        return (int) disclosures.stream().filter(d -> !existing.contains(d.rceptNo())).count();
    }

    static Object[] toRow(Disclosure d, LocalDateTime collectedAt) {
        String filer = d.filerName() == null ? "" : d.filerName();
        return new Object[] {
                d.rceptNo(),
                d.corpCode(),
                cut(d.reportName(), TITLE_MAX),
                cut(normalizeTitle(d.reportName()), TITLE_MAX),
                cut(filer, FILER_MAX),
                isExchange(filer),
                d.rceptDate(),
                collectedAt};
    }

    /** 연속 공백(줄바꿈 포함)을 한 칸으로, 앞뒤 공백 제거 (근거 E: "제목 + 여러 칸 공백 + (사유)") */
    static String normalizeTitle(String title) {
        return title == null ? "" : SPACES.matcher(title).replaceAll(" ").strip();
    }

    static boolean isExchange(String filerName) {
        return filerName != null && EXCHANGE_FILERS.contains(filerName.strip());
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
