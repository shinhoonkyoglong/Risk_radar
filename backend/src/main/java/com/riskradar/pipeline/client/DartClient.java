package com.riskradar.pipeline.client;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;

/**
 * DART OpenAPI 클라이언트.
 * <ul>
 *   <li>기업개황: {@code GET /company.json?corp_code=}</li>
 *   <li>공시검색: {@code GET /list.json} (기업별 또는 시장 전체, 접수일 기간)</li>
 * </ul>
 * 응답 {@code status}: 000 정상, 013 데이터 없음, 그 외는 오류(키 오류, 한도 초과 020 등).
 */
@Component
public class DartClient {

    /** 공시검색 한 페이지 최대 건수 */
    static final int PAGE_SIZE = 100;
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;
    /** 이 상태면 몇 번을 다시 불러도 안 된다 → Job 전체를 멈춘다 (키 오류·한도 초과·점검) */
    private static final Set<String> FATAL = Set.of("010", "011", "012", "020", "021", "800", "901");

    private final PipelineProperties.Dart dart;
    private final RestClient client;
    private final Throttle throttle;

    public DartClient(PipelineProperties properties) {
        this.dart = properties.dart();
        this.client = RestClient.builder().baseUrl(dart.baseUrl()).build();
        this.throttle = new Throttle(dart.callInterval());
    }

    /** 기업개황. DART에 없는 고유번호면 empty */
    public Optional<DartCompany> company(String corpCode) {
        Map<String, Object> body = get("/company.json", Map.of("corp_code", corpCode));
        String status = str(body, "status");
        if ("013".equals(status)) {
            return Optional.empty();
        }
        if (!"000".equals(status)) {
            throw error("기업개황 corp_code=" + corpCode, body);
        }
        return Optional.of(new DartCompany(
                corpCode,
                str(body, "corp_name"),
                emptyToNull(str(body, "stock_code")),
                str(body, "corp_cls"),
                emptyToNull(str(body, "induty_code"))));
    }

    /**
     * 공시검색 한 페이지. 접수일 오름차순이라 수집 중에 새 공시가 붙어도 앞 페이지가 밀리지 않는다.
     *
     * @param corpCode null이면 시장 전체 (DART 제한: 기간 3개월 이내)
     * @return 공시가 없으면(013) 빈 페이지
     */
    @SuppressWarnings("unchecked")
    public DisclosurePage disclosures(String corpCode, LocalDate from, LocalDate to, int pageNo) {
        Map<String, String> params = new LinkedHashMap<>();
        if (corpCode != null) {
            params.put("corp_code", corpCode);
        }
        params.put("bgn_de", from.format(YMD));
        params.put("end_de", to.format(YMD));
        params.put("sort", "date");
        params.put("sort_mth", "asc");
        params.put("page_no", String.valueOf(pageNo));
        params.put("page_count", String.valueOf(PAGE_SIZE));
        Map<String, Object> body = get("/list.json", params);
        String status = str(body, "status");
        if ("013".equals(status)) {
            return new DisclosurePage(pageNo, 0, List.of());
        }
        if (!"000".equals(status)) {
            throw error("공시검색 corp_code=" + corpCode + " " + from + "~" + to, body);
        }
        List<Disclosure> items = new ArrayList<>();
        Object list = body.get("list");
        if (list instanceof List<?> rows) {
            for (Object row : rows) {
                Map<String, Object> m = (Map<String, Object>) row;
                Object reportName = m.get("report_nm");
                items.add(new Disclosure(
                        str(m, "rcept_no"),
                        str(m, "corp_code"),
                        str(m, "corp_name"),
                        emptyToNull(str(m, "stock_code")),
                        reportName == null ? "" : reportName.toString(),   // 원본 제목은 공백까지 그대로 (근거 E)
                        str(m, "flr_nm"),
                        LocalDate.parse(str(m, "rcept_dt"), YMD),
                        emptyToNull(str(m, "rm"))));
            }
        }
        return new DisclosurePage(pageNo, intValue(body, "total_page"), items);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> get(String path, Map<String, String> params) {
        if (!StringUtils.hasText(dart.apiKey())) {
            throw new PipelineException("DART_API_KEY가 비어 있습니다 (.env 또는 환경변수)");
        }
        throttle.await();
        try {
            Map<String, Object> body = client.get()
                    .uri(uri -> {
                        uri.path(path).queryParam("crtfc_key", dart.apiKey());
                        params.forEach(uri::queryParam);
                        return uri.build();
                    })
                    .retrieve()
                    .body(Map.class);
            if (body == null) {
                throw new PipelineException("DART 응답이 비어 있습니다: " + path);
            }
            return body;
        } catch (RestClientException e) {
            throw new PipelineException("DART 호출 실패 " + path + ": " + e.getMessage(), e);
        }
    }

    private static DartApiException error(String what, Map<String, Object> body) {
        String status = str(body, "status");
        return new DartApiException(status, FATAL.contains(status),
                "DART " + what + " 오류: " + status + " " + str(body, "message"));
    }

    static String str(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString().trim();
    }

    static String emptyToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }

    private static int intValue(Map<String, Object> map, String key) {
        String value = str(map, key);
        return StringUtils.hasText(value) ? Integer.parseInt(value) : 0;
    }

    /**
     * @param corpCls    Y 유가증권, K 코스닥, N 코넥스, E 기타(상장폐지 등)
     * @param indutyCode KSIC 업종코드 (자릿수는 기업마다 다름)
     */
    public record DartCompany(String corpCode, String corpName, String stockCode, String corpCls, String indutyCode) {
    }

    /**
     * 공시 1건.
     *
     * @param reportName 원본 제목 (앞뒤·중간 공백 그대로)
     * @param filerName  제출인 (회사명, 유가증권시장본부, 코스닥시장본부 등)
     * @param remark     비고 (유: 유가증권 공시, 코: 코스닥, 정: 정정 등)
     */
    public record Disclosure(String rceptNo, String corpCode, String corpName, String stockCode, String reportName,
            String filerName, LocalDate rceptDate, String remark) {
    }

    /** @param totalPage 전체 페이지 수 (공시가 없으면 0) */
    public record DisclosurePage(int pageNo, int totalPage, List<Disclosure> items) {

        public boolean hasNext() {
            return pageNo < totalPage;
        }
    }

    /** DART가 000·013이 아닌 상태를 줬다. {@code fatal}이면 다시 불러도 소용없으므로 Job을 멈춘다 */
    public static class DartApiException extends PipelineException {

        private final String status;
        private final boolean fatal;

        public DartApiException(String status, boolean fatal, String message) {
            super(message);
            this.status = status;
            this.fatal = fatal;
        }

        public String status() {
            return status;
        }

        public boolean fatal() {
            return fatal;
        }
    }
}
