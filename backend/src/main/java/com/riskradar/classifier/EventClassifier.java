package com.riskradar.classifier;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import lombok.extern.slf4j.Slf4j;

/**
 * 순수 함수: 공시 1건 + 규칙 목록 → 이벤트 후보 0~1개 (합의서 4-1). DB를 쓰지 않는다.
 * <ul>
 *   <li>제목은 공백·가운뎃점을 지우고, 앞 대괄호 접두어를 떼고 비교한다 (4-2)</li>
 *   <li>여러 규칙에 걸리면 priority가 가장 큰 규칙 하나. 같으면 id가 작은 규칙 + 경고 로그</li>
 *   <li>회사 공시이고 제목에 {@code 철회}가 있으면 철회 공시: 괄호 안 원 공시명에 규칙을 돌려 유형을 얻는다 (4-3)</li>
 * </ul>
 */
@Slf4j
final class EventClassifier {

    static final String WITHDRAWAL_WORD = "철회";
    /** {@code 정정명령부과(2020.03.25.제출주요사항보고서(전환사채권발행결정))} 형태 (대괄호 없음) */
    static final String CORRECTION_ORDER = "정정명령부과";

    static final Comparator<ClassificationRule> RULE_ORDER =
            Comparator.comparingInt(ClassificationRule::priority).reversed().thenComparingLong(ClassificationRule::id);

    private final List<ClassificationRule> rules;

    EventClassifier(List<ClassificationRule> rules) {
        this.rules = rules.stream().sorted(RULE_ORDER).toList();
    }

    Classification classify(Disclosure disclosure) {
        TitleText.Split title = TitleText.split(disclosure.title());
        if (title.body().startsWith(CORRECTION_ORDER)) {
            // 금융감독원의 정정명령 자체는 사건이 아니다. 안에 원 공시명이 들어 있어 규칙에 걸리므로 먼저 뺀다
            return Classification.NONE;
        }
        if (!disclosure.exchange() && title.body().contains(WITHDRAWAL_WORD)) {
            String originName = withdrawnName(title.body());
            // 철회 공시의 정정은 원 철회가 이미 처리했으므로 다시 적용하지 않는다
            ClassificationRule rule = title.correction() || originName.isEmpty()
                    ? null
                    : match(originName, false, disclosure.rceptNo()).orElse(null);
            return new Classification.Withdrawal(originName, rule);
        }
        return match(title.body(), disclosure.exchange(), disclosure.rceptNo())
                .<Classification>map(rule -> new Classification.Event(rule, title.prefixes(), title.body()))
                .orElse(Classification.NONE);
    }

    Optional<ClassificationRule> match(String compactTitle, boolean exchange, String rceptNo) {
        ClassificationRule found = null;
        for (ClassificationRule rule : rules) {
            if (!rule.matches(compactTitle, exchange)) {
                continue;
            }
            if (found == null) {
                found = rule;
            } else {
                if (rule.priority() == found.priority()) {
                    log.warn("분류 규칙 priority 같음: rcept_no={}, 적용 {}({}), 무시 {}({})",
                            rceptNo, found.id(), found.name(), rule.id(), rule.name());
                }
                break;
            }
        }
        return Optional.ofNullable(found);
    }

    /**
     * 철회 공시 제목에서 원 공시명을 뽑는다 (4-3). {@code 철회}를 감싸는 괄호의 안쪽, {@code 철회} 앞까지.
     * <ul>
     *   <li>{@code 기타주요경영사항(유상증자결정(제3자배정)철회)} → {@code 유상증자결정(제3자배정)}</li>
     *   <li>{@code 기타주요경영사항(전환사채권발행결정-철회)} → {@code 전환사채권발행결정}</li>
     *   <li>괄호가 없으면 {@code 철회} 앞 전체</li>
     * </ul>
     */
    static String withdrawnName(String compactTitle) {
        int end = compactTitle.indexOf(WITHDRAWAL_WORD);
        int depth = 0;
        int open = -1;
        for (int i = end - 1; i >= 0; i--) {
            char c = compactTitle.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(') {
                if (depth == 0) {
                    open = i;
                    break;
                }
                depth--;
            }
        }
        String name = compactTitle.substring(open + 1, end);
        while (!name.isEmpty() && "-_:".indexOf(name.charAt(name.length() - 1)) >= 0) {
            name = name.substring(0, name.length() - 1);
        }
        return name;
    }
}
