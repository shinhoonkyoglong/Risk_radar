package com.riskradar.classifier;

import java.time.LocalDate;

import org.springframework.stereotype.Service;

import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;

import lombok.extern.slf4j.Slf4j;

/**
 * 임시 구현체 (합의서 4-5). 아무것도 분류하지 않고 빈 요약을 반환한다.
 * <p>파이프라인은 이 구현체를 호출하는 상태로 개발하고, 2주차에 실제 구현체로 교체한다.
 */
@Slf4j
@Service
public class NoOpEventClassificationService implements EventClassificationService {

    @Override
    public ClassificationSummary classifyPending() {
        log.debug("classifyPending: 임시 구현체라 분류하지 않음");
        return ClassificationSummary.empty();
    }

    @Override
    public ClassificationSummary reclassify(LocalDate from, LocalDate to) {
        log.debug("reclassify({} ~ {}): 임시 구현체라 분류하지 않음", from, to);
        return ClassificationSummary.empty();
    }
}
