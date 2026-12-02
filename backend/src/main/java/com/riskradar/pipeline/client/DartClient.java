package com.riskradar.pipeline.client;

import java.util.Map;
import java.util.Optional;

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
 * </ul>
 * 응답 {@code status}: 000 정상, 013 데이터 없음, 그 외는 오류(키 오류, 한도 초과 020 등).
 */
@Component
public class DartClient {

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
        Map<String, Object> body = get("/company.json", corpCode);
        String status = str(body, "status");
        if ("013".equals(status)) {
            return Optional.empty();
        }
        if (!"000".equals(status)) {
            throw new PipelineException("DART 기업개황 오류 corp_code=" + corpCode + ": " + status + " " + str(body, "message"));
        }
        return Optional.of(new DartCompany(
                corpCode,
                str(body, "corp_name"),
                emptyToNull(str(body, "stock_code")),
                str(body, "corp_cls"),
                emptyToNull(str(body, "induty_code"))));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> get(String path, String corpCode) {
        if (!StringUtils.hasText(dart.apiKey())) {
            throw new PipelineException("DART_API_KEY가 비어 있습니다 (.env 또는 환경변수)");
        }
        throttle.await();
        try {
            Map<String, Object> body = client.get()
                    .uri(uri -> uri.path(path)
                            .queryParam("crtfc_key", dart.apiKey())
                            .queryParam("corp_code", corpCode)
                            .build())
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

    static String str(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString().trim();
    }

    static String emptyToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }

    /**
     * @param corpCls    Y 유가증권, K 코스닥, N 코넥스, E 기타(상장폐지 등)
     * @param indutyCode KSIC 업종코드 (자릿수는 기업마다 다름)
     */
    public record DartCompany(String corpCode, String corpName, String stockCode, String corpCls, String indutyCode) {
    }
}
