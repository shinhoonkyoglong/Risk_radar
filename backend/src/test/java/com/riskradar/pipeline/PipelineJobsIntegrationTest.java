package com.riskradar.pipeline;

import static com.riskradar.pipeline.client.FakeApiServer.disclosureItem;
import static com.riskradar.pipeline.client.FakeApiServer.disclosureResponse;
import static com.riskradar.pipeline.client.FakeApiServer.stockItem;
import static com.riskradar.pipeline.client.FakeApiServer.stockResponse;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.riskradar.TestcontainersConfiguration;
import com.riskradar.common.code.ListingStatus;
import com.riskradar.pipeline.batch.JobLogListener;
import com.riskradar.pipeline.batch.PipelineJobConfig;
import com.riskradar.pipeline.batch.PipelineJobRunner;
import com.riskradar.pipeline.client.FakeApiServer;
import com.riskradar.pipeline.company.TargetCompanies;
import com.riskradar.pipeline.company.TargetCompanies.TargetCompany;

/**
 * 기업 마스터 → 주가 수집 → 공시 수집 Job을 실제 MySQL로 끝까지 돌린다. DART·금융위 API만 로컬 가짜 서버로 바꾼다.
 * Docker가 실행 중이어야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PipelineJobsIntegrationTest {

    private static final Pattern CORP_CODE = Pattern.compile("corp_code=(\\d{8})");
    private static final Pattern STOCK_CODE = Pattern.compile("likeSrtnCd=(\\w+)");
    private static final Pattern BAS_DT = Pattern.compile("basDt=(\\d{8})");

    /** 주가 수집 테스트가 바꿔 끼우는 "날짜 → 응답" */
    private static final AtomicReference<java.util.function.Function<String, String>> DAILY = new AtomicReference<>();
    /** 공시 수집 테스트가 바꿔 끼우는 "쿼리 → 공시검색 응답" */
    private static final AtomicReference<java.util.function.Function<String, String>> LIST = new AtomicReference<>();
    private static final Pattern PAGE_NO = Pattern.compile("page_no=(\\d+)");

    private static final FakeApiServer DART;
    private static final FakeApiServer STOCK;

    static {
        try {
            DART = new FakeApiServer("/company.json", query -> {
                Matcher m = CORP_CODE.matcher(query);
                String corpCode = m.find() ? m.group(1) : "";
                // 종목코드는 비워서 CSV 값을 쓰게 한다. 법인구분 K, 업종 264
                return """
                        {"status":"000","corp_code":"%s","corp_name":"DART이름%s","stock_code":"","corp_cls":"K","induty_code":"264"}
                        """.formatted(corpCode, corpCode);
            }).route("/list.json", query -> LIST.get().apply(query));
            STOCK = new FakeApiServer("/getStockPriceInfo_V2", query -> {
                Matcher history = STOCK_CODE.matcher(query);
                if (history.find()) {
                    // 상장폐지 기업 이력: 2024-03-29가 마지막 거래일
                    return stockResponse(1, "{\"item\":" + stockItem("20240329", history.group(1), "폐지", "KOSDAQ", "500") + "}");
                }
                Matcher day = BAS_DT.matcher(query);
                return DAILY.get().apply(day.find() ? day.group(1) : "");
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void apis(DynamicPropertyRegistry registry) {
        registry.add("riskradar.pipeline.dart.api-key", () -> "test-dart-key");
        registry.add("riskradar.pipeline.dart.base-url", DART::baseUrl);
        registry.add("riskradar.pipeline.dart.call-interval", () -> "0ms");
        registry.add("riskradar.pipeline.stock.service-key", () -> "test%2Fkey");
        registry.add("riskradar.pipeline.stock.base-url", STOCK::baseUrl);
        registry.add("riskradar.pipeline.stock.call-interval", () -> "0ms");
    }

    @AfterAll
    static void stopServers() {
        DART.close();
        STOCK.close();
    }

    @Autowired
    PipelineJobRunner runner;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JobLogListener jobLogListener;

    @Test
    @Order(1)
    void companyMasterLoadsAllTargets() {
        List<TargetCompany> targets = new TargetCompanies().load();

        assertThat(runner.run(PipelineJobConfig.COMPANY_MASTER, null, null)).isTrue();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM company WHERE is_target", Integer.class))
                .isEqualTo(targets.size());
        TargetCompany delisted = targets.stream()
                .filter(t -> t.listingStatus() == ListingStatus.DELISTED).findFirst().orElseThrow();
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT stock_code, corp_name, market, industry_group, listing_status, delisted_date FROM company WHERE corp_code = ?",
                delisted.corpCode());
        assertThat(row.get("stock_code")).isEqualTo(delisted.stockCode());
        assertThat(row.get("corp_name")).isEqualTo("DART이름" + delisted.corpCode());
        assertThat(row.get("market")).isEqualTo("KOSDAQ");
        assertThat(row.get("industry_group")).isEqualTo("SEMICONDUCTOR_ELECTRONICS");
        assertThat(row.get("listing_status")).isEqualTo("DELISTED");
        assertThat(row.get("delisted_date").toString()).isEqualTo("2024-03-30");

        Map<String, Object> log = lastLog(PipelineJobConfig.COMPANY_MASTER);
        assertThat(log.get("status")).isEqualTo("SUCCESS");
        assertThat(((Number) log.get("write_count")).intValue()).isEqualTo(targets.size());
    }

    @Test
    @Order(2)
    void stockPricesAreUpsertedForBusinessDaysOnly() {
        List<TargetCompany> listed = new TargetCompanies().load().stream()
                .filter(t -> t.listingStatus() == ListingStatus.LISTED).limit(2).toList();
        // 2025-06-03은 대통령 선거로 휴장 (market_holiday) → 호출하지 않아야 한다
        DAILY.set(basDt -> stockResponse(3, "{\"item\":["
                + stockItem(basDt, listed.get(0).stockCode(), "a", "KOSPI", "1000") + ","
                + stockItem(basDt, listed.get(1).stockCode(), "b", "KOSDAQ", "2000") + ","
                + stockItem(basDt, "999999", "대상아님", "KOSDAQ", "1") + "]}"));
        int callsBefore = STOCK.rawQueries.size();

        LocalDate from = LocalDate.of(2025, 6, 2);
        LocalDate to = LocalDate.of(2025, 6, 4);
        assertThat(runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, from, to)).isTrue();
        assertThat(runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, from, to)).isTrue();   // 다시 실행해도 중복 없음

        assertThat(STOCK.rawQueries.subList(callsBefore, STOCK.rawQueries.size()))
                .noneMatch(q -> q.contains("basDt=20250603"));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_price_daily WHERE trade_date BETWEEN ? AND ?", Integer.class, from, to))
                .isEqualTo(4);   // 영업일 2일 × 대상 2곳
        assertThat(jdbc.queryForObject(
                "SELECT close_price FROM stock_price_daily WHERE corp_code = ? AND trade_date = ?", Long.class,
                listed.get(1).corpCode(), from)).isEqualTo(2000L);
        assertThat(lastLog(PipelineJobConfig.STOCK_PRICE_COLLECT).get("status")).isEqualTo("SUCCESS");
    }

    @Test
    @Order(3)
    void missingBusinessDayFailsButLatestEmptyDayIsOnlyAWarning() {
        TargetCompany one = new TargetCompanies().load().stream()
                .filter(t -> t.listingStatus() == ListingStatus.LISTED).findFirst().orElseThrow();
        String withData = stockResponse(1, "{\"item\":" + stockItem("20250609", one.stockCode(), "a", "KOSPI", "1") + "}");

        // 마지막 날(06-10)만 비었다 → 아직 발표 전으로 보고 성공
        DAILY.set(basDt -> basDt.equals("20250610") ? stockResponse(0, "\"\"") : withData.replace("20250609", basDt));
        assertThat(runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, LocalDate.of(2025, 6, 9), LocalDate.of(2025, 6, 10)))
                .isTrue();
        assertThat(lastLog(PipelineJobConfig.STOCK_PRICE_COLLECT).get("message").toString()).contains("2025-06-10");

        // 중간 날(06-09)이 비었다 → 빠진 날로 보고 실패
        DAILY.set(basDt -> basDt.equals("20250609") ? stockResponse(0, "\"\"") : withData.replace("20250609", basDt));
        assertThat(runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, LocalDate.of(2025, 6, 9), LocalDate.of(2025, 6, 10)))
                .isFalse();
        Map<String, Object> failed = lastLog(PipelineJobConfig.STOCK_PRICE_COLLECT);
        assertThat(failed.get("status")).isEqualTo("FAILED");
        assertThat(failed.get("message").toString()).contains("2025-06-09");
    }

    @Test
    @Order(4)
    void shortRangeCollectsWholeMarketAndKeepsTargetsOnly() {
        List<TargetCompany> listed = new TargetCompanies().load().stream()
                .filter(t -> t.listingStatus() == ListingStatus.LISTED).limit(2).toList();
        String exchange = disclosureItem("20250609900001", listed.get(0).corpCode(), "관리종목지정    (감사의견 거절)", "코스닥시장본부");
        String other = disclosureItem("20250609800002", "99999999", "대상 아닌 회사 공시", "다른회사");
        String company = disclosureItem("20250610800003", listed.get(1).corpCode(), "주요사항보고서(유상증자결정)", "회사");
        LIST.set(query -> {
            if (query.contains("corp_code=")) {
                throw new AssertionError("짧은 기간은 시장 전체로 조회해야 한다: " + query);
            }
            Matcher page = PAGE_NO.matcher(query);
            return page.find() && page.group(1).equals("1")
                    ? disclosureResponse(1, 2, exchange + "," + other)
                    : disclosureResponse(2, 2, company);
        });
        LocalDate from = LocalDate.of(2025, 6, 9);
        LocalDate to = LocalDate.of(2025, 6, 10);

        assertThat(runner.run(PipelineJobConfig.DISCLOSURE_COLLECT, from, to)).isTrue();
        assertThat(lastLog(PipelineJobConfig.DISCLOSURE_COLLECT).get("write_count")).isEqualTo(2);
        assertThat(runner.run(PipelineJobConfig.DISCLOSURE_COLLECT, from, to)).isTrue();   // 다시 받아도 새 공시 0건

        Map<String, Object> again = lastLog(PipelineJobConfig.DISCLOSURE_COLLECT);
        assertThat(again.get("status")).isEqualTo("SUCCESS");
        assertThat(again.get("write_count")).isEqualTo(0);
        assertThat(again.get("message").toString()).contains("분류: 대상");   // 2단계(분류 Step)까지 돌았다
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM disclosure_staging WHERE rcept_date BETWEEN ? AND ?",
                Integer.class, from, to)).isEqualTo(2);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT report_name, title_normalized, is_exchange, classified_at FROM disclosure_staging WHERE rcept_no = ?",
                "20250609900001");
        assertThat(row.get("report_name")).isEqualTo("관리종목지정    (감사의견 거절)");
        assertThat(row.get("title_normalized")).isEqualTo("관리종목지정 (감사의견 거절)");
        assertThat(row.get("is_exchange")).isEqualTo(true);
        assertThat(row.get("classified_at")).isNotNull();   // 수집 Step이 커밋된 뒤 분류 Step이 분류했다 (4-4)

        // 거래소 "관리종목지정" 공시 → MANAGED_STOCK 이벤트 (규칙 seed: V202612021410, filer EXCHANGE)
        Map<String, Object> event = jdbc.queryForMap(
                "SELECT event_type, status, corp_code FROM risk_event WHERE rcept_no = ?", "20250609900001");
        assertThat(event.get("event_type")).isEqualTo("MANAGED_STOCK");
        assertThat(event.get("status")).isEqualTo("ACTIVE");
        assertThat(event.get("corp_code")).isEqualTo(listed.get(0).corpCode());
    }

    @Test
    @Order(5)
    void longRangeCollectsPerCompanySkippingEarlierDelisted() {
        List<TargetCompany> targets = new TargetCompanies().load();
        List<TargetCompany> listed = targets.stream().filter(t -> t.listingStatus() == ListingStatus.LISTED).toList();
        String ok = listed.get(0).corpCode();
        String broken = listed.get(1).corpCode();
        LIST.set(query -> {
            if (query.contains("corp_code=" + ok)) {
                return disclosureResponse(1, 1, disclosureItem("20250115800009", ok, "감사보고서제출", "회사"));
            }
            if (query.contains("corp_code=" + broken)) {
                return "{\"status\":\"100\",\"message\":\"필드의 부적절한 값\"}";
            }
            return "{\"status\":\"013\",\"message\":\"조회된 데이타가 없습니다.\"}";
        });
        int callsBefore = DART.rawQueries.size();

        // 테스트의 상장폐지 기업은 모두 2024-03-30 폐지 → 2025년 기간에는 부르지 않는다
        assertThat(runner.run(PipelineJobConfig.DISCLOSURE_COLLECT, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 31)))
                .isTrue();

        List<String> calls = DART.rawQueries.subList(callsBefore, DART.rawQueries.size());
        assertThat(calls).allMatch(q -> q.contains("corp_code=")).hasSize(listed.size());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM disclosure_staging WHERE rcept_no = '20250115800009'",
                Integer.class)).isEqualTo(1);
        Map<String, Object> log = lastLog(PipelineJobConfig.DISCLOSURE_COLLECT);
        assertThat(log.get("status")).isEqualTo("SUCCESS");
        assertThat(log.get("fail_count")).isEqualTo(1);
        assertThat(log.get("message").toString()).contains(broken);
    }

    @Test
    @Order(6)
    void runningRowLeftByShutdownIsClosedOnStartup() {
        jdbc.update("INSERT INTO batch_job_log (job_name, status, started_at) VALUES ('STOCK_PRICE_COLLECT', 'RUNNING', NOW())");

        jobLogListener.closeInterruptedRuns();   // 서버 시작 때 불리는 것과 같은 메서드

        Map<String, Object> log = lastLog(PipelineJobConfig.STOCK_PRICE_COLLECT);
        assertThat(log.get("status")).isEqualTo("FAILED");
        assertThat(log.get("message").toString()).contains("중단");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_log WHERE status = 'RUNNING'", Integer.class))
                .isZero();
    }

    private Map<String, Object> lastLog(String jobName) {
        return jdbc.queryForMap("SELECT status, write_count, fail_count, message FROM batch_job_log WHERE job_name = ? "
                + "ORDER BY id DESC LIMIT 1", jobName);
    }
}
