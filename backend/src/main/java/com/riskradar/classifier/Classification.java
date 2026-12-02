package com.riskradar.classifier;

import java.util.List;

/** {@link EventClassifier} 결과: 공시 1건 → 이벤트 후보 0~1개 (합의서 4-1). */
sealed interface Classification {

    /** 규칙에 안 걸림 */
    record None() implements Classification {
    }

    /**
     * 위험 이벤트 후보.
     *
     * @param prefixes 뗀 대괄호 접두어 ({@code 기재정정} 등)
     * @param body     접두어를 뗀 제목 (compact). 정정 공시의 원 공시를 찾을 때 비교한다 (4-3)
     */
    record Event(ClassificationRule rule, List<String> prefixes, String body) implements Classification {

        boolean correction() {
            return prefixes.stream().anyMatch(TitleText.CORRECTION_PREFIXES::contains);
        }
    }

    /**
     * 회사가 낸 철회 공시 (4-3). 원 공시명에서 뽑은 유형으로 원 이벤트를 찾는다.
     *
     * @param originName 제목에서 뽑은 원 공시명 (compact)
     * @param rule       원 공시명에 걸린 규칙. 없으면 위험 이벤트가 아닌 공시의 철회라 무시한다
     */
    record Withdrawal(String originName, ClassificationRule rule) implements Classification {

        boolean ignorable() {
            return rule == null;
        }
    }

    Classification NONE = new None();

    /** 이벤트를 만들거나 바꿀 일이 없는 결과 (규칙 미해당, 위험 이벤트가 아닌 공시의 철회) */
    default boolean noEvent() {
        return this instanceof None || (this instanceof Withdrawal w && w.ignorable());
    }
}
