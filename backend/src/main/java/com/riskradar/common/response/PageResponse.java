package com.riskradar.common.response;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/**
 * 목록(페이징) 응답의 data 부분 (합의서 11장).
 * <pre>{ "content": [ ... ], "page": 0, "size": 20, "totalElements": 284 }</pre>
 * Spring {@link Page}를 그대로 내보내지 않는다 (필드가 많고 버전마다 형식이 달라짐).
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    public static <S, T> PageResponse<T> from(Page<S> page, Function<S, T> mapper) {
        return from(page.map(mapper));
    }
}
