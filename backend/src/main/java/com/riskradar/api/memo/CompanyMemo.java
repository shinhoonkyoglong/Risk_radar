package com.riskradar.api.memo;

import java.time.LocalDateTime;

/** 기업 메모 응답 (docs/service-design.md 5-4). {@code updatedAt}이 {@code createdAt}과 다르면 수정된 메모 */
public record CompanyMemo(long id, String corpCode, String content, LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
