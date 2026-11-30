/**
 * 데이터 파이프라인: 수집, 품질 게이트, 재무 계산, 점수 엔진, 스케줄러. (담당: 신훈교)
 * <p>의존성 규칙: {@code api}, {@code auth}를 참조하지 않는다. 필요한 것은 {@code common}을 통해서만 연결한다.
 */
package com.riskradar.pipeline;
