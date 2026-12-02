package com.riskradar.classifier;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;
import com.riskradar.common.event.RiskEventsClassifiedEvent;

import lombok.extern.slf4j.Slf4j;

/**
 * 규칙 기반 공시 이벤트 분류 (합의서 4장).
 * <ul>
 *   <li>한 번에 하나만 실행 ({@link ClassificationLock}). 실행 중이면 기다리지 않고 0건 요약</li>
 *   <li>{@code rcept_no} 오름차순으로 공시마다 자기 {@code REQUIRES_NEW} 트랜잭션. 원 공시가 정정보다 먼저 저장된다</li>
 *   <li>공시 하나가 실패하면 그 공시만 건너뛰고 {@code classified_at}을 남겨 다음 실행에서 다시 시도한다</li>
 *   <li>{@link #classifyPending}만 묶음({@value #CHUNK}건)마다 커밋 뒤 {@link RiskEventsClassifiedEvent}를 발행한다 (8장)</li>
 * </ul>
 */
@Slf4j
@Service
public class RuleBasedEventClassificationService implements EventClassificationService {

    static final int CHUNK = 500;

    private static final RowMapper<Disclosure> DISCLOSURE = (rs, i) -> new Disclosure(
            rs.getString("rcept_no"), rs.getString("corp_code"), rs.getString("title_normalized"),
            rs.getBoolean("is_exchange"), rs.getObject("rcept_date", LocalDate.class));

    private final ClassificationLock lock;
    private final ClassificationRuleReader ruleReader;
    private final EventResolver resolver;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNew;
    private final ApplicationEventPublisher publisher;

    public RuleBasedEventClassificationService(ClassificationLock lock, ClassificationRuleReader ruleReader,
            EventResolver resolver, JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
            ApplicationEventPublisher publisher) {
        this.lock = lock;
        this.ruleReader = ruleReader;
        this.resolver = resolver;
        this.jdbc = jdbc;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.publisher = publisher;
    }

    @Override
    public ClassificationSummary classifyPending() {
        return lock.tryRun(() -> run(null, null)).orElseGet(ClassificationSummary::empty);
    }

    @Override
    public ClassificationSummary reclassify(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new IllegalArgumentException("재분류 기간이 잘못됐습니다: " + from + " ~ " + to);
        }
        return lock.tryRun(() -> {
            Integer reverted = requiresNew.execute(tx -> resolver.revertStatusChangesBy(from, to, LocalDateTime.now()));
            log.info("재분류 {} ~ {}: 기간 안 정정·철회가 바꾼 상태 {}건 되돌림", from, to, reverted);
            return run(from, to);
        }).orElseGet(ClassificationSummary::empty);
    }

    /** from·to가 null이면 미분류 공시 전체, 있으면 그 기간 공시 재분류 (알림 이벤트 발행 안 함) */
    private ClassificationSummary run(LocalDate from, LocalDate to) {
        boolean pending = from == null;
        EventClassifier classifier = new EventClassifier(ruleReader.enabledRules());
        Counts counts = new Counts();
        String after = "";
        List<Disclosure> chunk;
        while (!(chunk = load(from, to, after)).isEmpty()) {
            List<Long> newEventIds = new ArrayList<>();
            // 대부분(실제 데이터 94%)은 규칙에 안 걸린다. 이벤트 행도 없으면 할 일이 classified_at뿐이라 묶음으로 한 번에 갱신
            Set<String> withEvent = resolver.rceptNosWithEvent(chunk.stream().map(Disclosure::rceptNo).toList());
            List<String> nothingToDo = new ArrayList<>();
            for (Disclosure disclosure : chunk) {
                try {
                    Classification classification = classifier.classify(disclosure);
                    if (classification.noEvent() && !withEvent.contains(disclosure.rceptNo())) {
                        nothingToDo.add(disclosure.rceptNo());
                        counts.add(EventResolver.Outcome.Kind.SKIPPED);
                        continue;
                    }
                    EventResolver.Outcome outcome = requiresNew.execute(
                            tx -> resolver.apply(disclosure, classification, LocalDateTime.now()));
                    counts.add(outcome.kind());
                    if (outcome.newEventId() != null) {
                        newEventIds.add(outcome.newEventId());
                    }
                } catch (RuntimeException e) {
                    counts.failed++;
                    log.warn("공시 분류 실패 rcept_no={} (다음 실행에서 다시 시도): {}", disclosure.rceptNo(), e.toString());
                }
            }
            if (!nothingToDo.isEmpty()) {
                requiresNew.executeWithoutResult(tx -> resolver.markClassified(nothingToDo, LocalDateTime.now()));
            }
            after = chunk.getLast().rceptNo();
            if (pending && !newEventIds.isEmpty()) {
                publish(newEventIds);
            }
        }
        log.info("공시 분류{} 완료: 대상 {}, 이벤트 {}, 검토 필요 {}, 철회 반영 {}, 규칙 미해당 {}, 실패 {}",
                pending ? "" : " (재분류 " + from + " ~ " + to + ")",
                counts.total, counts.classified, counts.needsReview, counts.withdrew, counts.skipped, counts.failed);
        return new ClassificationSummary(counts.total, counts.classified, counts.needsReview, counts.skipped);
    }

    private List<Disclosure> load(LocalDate from, LocalDate to, String after) {
        String columns = "SELECT rcept_no, corp_code, title_normalized, is_exchange, rcept_date FROM disclosure_staging ";
        if (from == null) {
            return jdbc.query(columns + "WHERE classified_at IS NULL AND rcept_no > ? ORDER BY rcept_no LIMIT ?",
                    DISCLOSURE, after, CHUNK);
        }
        return jdbc.query(columns + "WHERE rcept_date BETWEEN ? AND ? AND rcept_no > ? ORDER BY rcept_no LIMIT ?",
                DISCLOSURE, from, to, after, CHUNK);
    }

    /** 커밋된 뒤라 리스너가 새 이벤트를 읽을 수 있다. 알림 실패가 분류를 실패시키지 않도록 예외는 로그만 */
    private void publish(List<Long> newEventIds) {
        try {
            publisher.publishEvent(new RiskEventsClassifiedEvent(newEventIds));
        } catch (RuntimeException e) {
            log.warn("RiskEventsClassifiedEvent 처리 실패 (이벤트 {}건): {}", newEventIds.size(), e.toString());
        }
    }

    private static final class Counts {
        int total;
        int classified;
        int needsReview;
        int withdrew;
        int skipped;
        int failed;

        void add(EventResolver.Outcome.Kind kind) {
            total++;
            switch (kind) {
                case ACTIVE -> classified++;
                case NEEDS_REVIEW -> needsReview++;
                case WITHDREW -> withdrew++;
                case SKIPPED -> skipped++;
            }
        }
    }
}
