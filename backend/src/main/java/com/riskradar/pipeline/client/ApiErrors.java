package com.riskradar.pipeline.client;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import com.riskradar.pipeline.PipelineException;

/**
 * 외부 API 호출 실패를 Job 오류로 바꾼다. <b>인증키가 오류 메시지·로그·batch_job_log에 남지 않게</b> 한다.
 * <p>RestClient의 {@code ResourceAccessException} 등은 메시지에 요청 URL 전체(쿼리의 {@code crtfc_key}·{@code serviceKey} 포함)를 담는다.
 * 그래서 메시지에서 키를 가리고, 원래 예외는 cause로 붙이지 않는다 (스택 트레이스 출력 시 cause 메시지가 그대로 찍히므로).
 */
final class ApiErrors {

    static final String MASK = "***";
    private static final Pattern KEY_PARAM = Pattern.compile("((?:crtfc_key|serviceKey)=)[^&\\s\"'<>]*",
            Pattern.CASE_INSENSITIVE);

    private ApiErrors() {
    }

    /** @param secrets 가릴 키 (원문 그대로. URL 인코딩·디코딩된 형태도 함께 가린다) */
    static PipelineException callFailed(String what, RestClientException e, String... secrets) {
        return new PipelineException(what + ": " + e.getClass().getSimpleName() + " " + mask(e.getMessage(), secrets));
    }

    static String mask(String text, String... secrets) {
        if (text == null) {
            return "";
        }
        String masked = text;
        for (String secret : secrets) {
            if (!StringUtils.hasText(secret)) {
                continue;
            }
            masked = masked.replace(secret, MASK)
                    .replace(URLEncoder.encode(secret, StandardCharsets.UTF_8), MASK);
            try {
                masked = masked.replace(URLDecoder.decode(secret, StandardCharsets.UTF_8), MASK);
            } catch (IllegalArgumentException ignored) {
                // 디코딩할 수 없는 키면 원문·인코딩만 가린다
            }
        }
        // 다른 인코딩으로 찍혀도 파라미터 값은 통째로 가린다
        return KEY_PARAM.matcher(masked).replaceAll("$1" + MASK);
    }
}
