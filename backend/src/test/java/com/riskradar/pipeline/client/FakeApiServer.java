package com.riskradar.pipeline.client;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.sun.net.httpserver.HttpServer;

/** 외부 API 대신 띄우는 로컬 HTTP 서버. 요청 쿼리 문자열(원문)을 기록하고, 함수로 응답 JSON을 만든다. */
public class FakeApiServer implements AutoCloseable {

    private final HttpServer server;
    public final List<String> rawQueries = new CopyOnWriteArrayList<>();

    public FakeApiServer(String path, Function<String, String> responder) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        route(path, responder);
        server.start();
    }

    /** 경로를 하나 더 붙인다 (DART company.json + list.json처럼) */
    public FakeApiServer route(String path, Function<String, String> responder) {
        server.createContext(path, exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            rawQueries.add(query);
            byte[] body = responder.apply(query).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        return this;
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /** DART 공시검색 응답. items는 {@link #disclosureItem} 을 쉼표로 이은 것 */
    public static String disclosureResponse(int pageNo, int totalPage, String items) {
        return """
                {"status":"000","message":"정상","page_no":%d,"page_count":100,"total_count":0,"total_page":%d,"list":[%s]}
                """.formatted(pageNo, totalPage, items);
    }

    public static String disclosureItem(String rceptNo, String corpCode, String reportName, String filer) {
        return """
                {"corp_cls":"K","corp_name":"회사","corp_code":"%s","stock_code":"000000","report_nm":"%s",
                 "rcept_no":"%s","flr_nm":"%s","rcept_dt":"%s","rm":""}
                """.formatted(corpCode, reportName, rceptNo, filer, rceptNo.substring(0, 8));
    }

    /** DART 다중회사 주요계정 응답. items는 {@link #accountItem}을 쉼표로 이은 것 */
    public static String financialResponse(String items) {
        return "{\"status\":\"000\",\"message\":\"정상\",\"list\":[" + items + "]}";
    }

    public static String accountItem(String corpCode, String fsDiv, String sjDiv, String name, String rceptNo,
            String amount, String cumulative) {
        return """
                {"rcept_no":"%s","bsns_year":"2024","corp_code":"%s","stock_code":"000000","reprt_code":"11014",
                 "account_nm":"%s","fs_div":"%s","fs_nm":"연결재무제표","sj_div":"%s","sj_nm":"재무상태표",
                 "thstrm_nm":"제1기","thstrm_dt":"2024.09.30 현재","thstrm_amount":"%s"%s,"currency":"KRW"}
                """.formatted(rceptNo, corpCode, name, fsDiv, sjDiv, amount,
                cumulative == null ? "" : ",\"thstrm_add_amount\":\"" + cumulative + "\"");
    }

    /** 금융위 주가 API 응답 */
    public static String stockResponse(long totalCount, String items) {
        return """
                {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},
                 "body":{"numOfRows":5000,"pageNo":1,"totalCount":%d,"items":%s}}}
                """.formatted(totalCount, items);
    }

    public static String stockItem(String basDt, String code, String name, String market, String close) {
        return """
                {"basDt":"%s","srtnCd":"%s","isinCd":"KR7%s000","itmsNm":"%s","mrktCtg":"%s","clpr":"%s",
                 "trqu":"1234","mrktTotAmt":"5000000000"}
                """.formatted(basDt, code, code, name, market, close);
    }
}
