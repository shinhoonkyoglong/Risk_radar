package com.riskradar.pipeline.batch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;

class ClassifyStepTest {

    @Test
    void summaryCountsGoToMessage() {
        String message = PipelineJobConfig.classify(stub(() -> new ClassificationSummary(10, 3, 1, 6)));
        assertThat(message).isEqualTo("분류: 대상 10 / 이벤트 3 / 검토 필요 1 / 규칙 미해당 6");
    }

    @Test
    void classifierFailureDoesNotFailTheJob() {
        String message = PipelineJobConfig.classify(stub(() -> {
            throw new IllegalStateException("규칙 테이블 없음");
        }));
        assertThat(message).startsWith("분류 실패").contains("규칙 테이블 없음");
    }

    private static EventClassificationService stub(java.util.function.Supplier<ClassificationSummary> pending) {
        return new EventClassificationService() {
            @Override
            public ClassificationSummary classifyPending() {
                return pending.get();
            }

            @Override
            public ClassificationSummary reclassify(LocalDate from, LocalDate to) {
                return ClassificationSummary.empty();
            }
        };
    }
}
