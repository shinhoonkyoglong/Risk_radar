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
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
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
