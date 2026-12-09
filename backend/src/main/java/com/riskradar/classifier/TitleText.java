package com.riskradar.classifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 공시 제목 정리 (합의서 4-2·4-3).
 * <ul>
 *   <li>{@link #compact}: 공백과 가운뎃점을 모두 지운다. {@code 횡령ㆍ배임} = {@code 횡령·배임} = {@code 횡령 배임} = {@code 횡령배임}</li>
 *   <li>{@link #split}: 제목 앞 대괄호 접두어({@code [기재정정]} 등)를 모두 떼어 따로 돌려준다</li>
 * </ul>
 */
final class TitleText {

    /** 정정 공시 접두어 (근거 K). 이 중 하나라도 붙어 있으면 정정 공시 */
    static final Set<String> CORRECTION_PREFIXES = Set.of("기재정정", "첨부정정", "첨부추가", "정정명령부과");

    /** 공백(전각 포함)과 가운뎃점 류: ㆍ(U+318D) ·(U+00B7) •(U+2022) ‧(U+2027) ・(U+30FB) ∙(U+2219) */
    private static final Pattern IGNORED = Pattern.compile("[\\s\\u3000\\u318D\\u00B7\\u2022\\u2027\\u30FB\\u2219]+");

    private TitleText() {
    }

    static String compact(String text) {
        return text == null ? "" : IGNORED.matcher(text).replaceAll("");
    }

    /** @return 접두어(대괄호 안, compact)와 나머지 제목(compact) */
    static Split split(String title) {
        String rest = compact(title);
        List<String> prefixes = new ArrayList<>();
        while (rest.startsWith("[")) {
            int close = rest.indexOf(']');
            if (close < 0) {
                break;
            }
            prefixes.add(rest.substring(1, close));
            rest = rest.substring(close + 1);
        }
        return new Split(List.copyOf(prefixes), rest);
    }

    record Split(List<String> prefixes, String body) {

        boolean correction() {
            return prefixes.stream().anyMatch(CORRECTION_PREFIXES::contains);
        }
    }
}
