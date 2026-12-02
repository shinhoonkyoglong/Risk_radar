package com.riskradar.pipeline.client;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;

/**
 * 금융위원회 주식시세정보 ({@code getStockPriceInfo_V2}).
 * <ul>
 *   <li>하루 1회 호출로 전 종목 수신 (근거 C). 상장폐지 종목도 과거 시세 조회 가능</li>
 *   <li>당일 데이터는 없고 전 영업일 이전만 있다</li>
 *   <li>인증키는 이미 URL 인코딩된 값이라 쿼리 문자열에 그대로 붙인다 (다시 인코딩하면 키 오류)</li>
 *   <li>{@code beginBasDt}는 이상, {@code endBasDt}는 미만</li>
 * </ul>
 */
@Component
public class StockPriceClient {

    private static final DateTimeFormatter BASIC = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int PAGE_SIZE = 5000;

    private final PipelineProperties.Stock stock;
    private final RestClient client;
    private final Throttle throttle;

    public StockPriceClient(PipelineProperties properties) {
        this.stock = properties.stock();
        this.client = RestClient.create();
        this.throttle = new Throttle(stock.callInterval());
    }

    /** 특정 거래일의 전 종목 시세. 휴장일이거나 아직 발표 전이면 빈 목록 */
    public List<StockPrice> pricesOn(LocalDate date) {
        return fetchAll("&basDt=" + date.format(BASIC));
    }

    /** 한 종목의 기간 시세 (양끝 포함). 상장폐지 기업의 마지막 거래일·시장 확인용 */
    public List<StockPrice> history(String stockCode, LocalDate from, LocalDate to) {
        List<StockPrice> rows = fetchAll("&likeSrtnCd=" + stockCode
                + "&beginBasDt=" + from.format(BASIC)
                + "&endBasDt=" + to.plusDays(1).format(BASIC));
        return rows.stream().filter(row -> stockCode.equals(row.stockCode())).toList();
    }

    private List<StockPrice> fetchAll(String condition) {
        if (!StringUtils.hasText(stock.serviceKey())) {
            throw new PipelineException("DATA_GO_KR_KEY가 비어 있습니다 (.env 또는 환경변수)");
        }
        List<StockPrice> result = new ArrayList<>();
        for (int page = 1; ; page++) {
            Map<String, Object> body = call(condition, page);
            List<Map<String, Object>> items = items(body);
            for (Map<String, Object> item : items) {
                result.add(toPrice(item));
            }
            long total = number(body.get("totalCount"));
            if (items.isEmpty() || (long) page * PAGE_SIZE >= total) {
                return result;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String condition, int page) {
        URI uri = URI.create(stock.baseUrl() + "/getStockPriceInfo_V2?serviceKey=" + stock.serviceKey()
                + "&resultType=json&numOfRows=" + PAGE_SIZE + "&pageNo=" + page + condition);
        throttle.await();
        try {
            Map<String, Object> root = client.get().uri(uri).retrieve().body(Map.class);
            Map<String, Object> response = root == null ? null : (Map<String, Object>) root.get("response");
            if (response == null) {
                throw new PipelineException("주가 API 응답 형식이 다릅니다: " + root);
            }
            Map<String, Object> header = (Map<String, Object>) response.get("header");
            String resultCode = header == null ? null : String.valueOf(header.get("resultCode"));
            if (!"00".equals(resultCode)) {
                throw new PipelineException("주가 API 오류: " + header);
            }
            return (Map<String, Object>) response.get("body");
        } catch (RestClientException e) {
            // 키 오류 등은 JSON이 아니라 XML로 와서 여기서 걸린다
            throw ApiErrors.callFailed("주가 API 호출 실패 (인증키 확인)", e, stock.serviceKey());
        }
    }

    /** {@code items}는 결과가 없으면 빈 문자열, 1건이면 객체, 여러 건이면 배열로 온다 */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> items(Map<String, Object> body) {
        if (body == null || !(body.get("items") instanceof Map<?, ?> items)) {
            return List.of();
        }
        Object item = items.get("item");
        if (item instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }
        if (item instanceof Map<?, ?> single) {
            return List.of((Map<String, Object>) single);
        }
        return List.of();
    }

    static StockPrice toPrice(Map<String, Object> item) {
        return new StockPrice(
                LocalDate.parse(String.valueOf(item.get("basDt")), BASIC),
                String.valueOf(item.get("srtnCd")),
                String.valueOf(item.get("itmsNm")),
                String.valueOf(item.get("mrktCtg")),
                decimal(item.get("clpr")),
                item.get("trqu") == null ? null : number(item.get("trqu")),
                decimal(item.get("mrktTotAmt")));
    }

    private static long number(Object value) {
        return value == null ? 0 : new BigDecimal(value.toString().trim()).longValue();
    }

    private static BigDecimal decimal(Object value) {
        return value == null || value.toString().isBlank() ? null : new BigDecimal(value.toString().trim());
    }

    /**
     * @param market KOSPI / KOSDAQ / KONEX
     */
    public record StockPrice(LocalDate tradeDate, String stockCode, String name, String market,
            BigDecimal closePrice, Long volume, BigDecimal marketCap) {
    }
}
