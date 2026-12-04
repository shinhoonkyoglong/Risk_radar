package com.riskradar.api.company;

import java.time.LocalDate;

import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.Market;
import com.riskradar.common.code.RiskGrade;

/**
 * 기업 목록 한 줄 (F101). 점수 계산 전이면 점수·등급 필드가 모두 null.
 *
 * @param industryGroup        업종 묶음. 업종코드가 없는 기업은 null
 * @param baseDate             점수 기준일
 * @param lastGradeChangeDate  마지막으로 등급이 바뀐 기준일 (바뀐 적 없으면 null)
 * @param lastGradeChangeFrom  그때 바뀌기 전 등급 (화면에서 상승·하락 표시)
 * @param mine                 로그인 회원의 담당 기업인지
 */
public record CompanySummary(
        String corpCode,
        String stockCode,
        String corpName,
        Market market,
        IndustryGroup industryGroup,
        String industryName,
        ListingStatus listingStatus,
        LocalDate delistedDate,
        LocalDate baseDate,
        Integer totalScore,
        RiskGrade grade,
        LocalDate lastGradeChangeDate,
        RiskGrade lastGradeChangeFrom,
        boolean mine) {
}
