package com.riskradar.common.response;

import java.util.List;

/**
 * 목록(페이징) 응답의 data 부분 (합의서 11장).
 * <pre>{ "content": [ ... ], "page": 0, "size": 20, "totalElements": 284 }</pre>
 * 목록 SQL(LIMIT·OFFSET)과 건수 SQL 결과로 직접 만든다.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements) {
}
