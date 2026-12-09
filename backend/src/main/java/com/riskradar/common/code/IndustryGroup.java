package com.riskradar.common.code;

/**
 * 업종 묶음 (합의서 7-1). 필터·회원 담당 업종에 쓴다. 초안이며 실제 대상 기업 분포를 보고 조정한다.
 * <p>화면 표시명은 프런트엔드 코드표에서 관리한다.
 */
public enum IndustryGroup {
    SEMICONDUCTOR_ELECTRONICS,
    AUTO_PARTS,
    CHEMICAL_MATERIAL,
    BIO_PHARMA,
    STEEL_METAL,
    MACHINERY,
    CONSTRUCTION,
    FOOD_BEVERAGE,
    CONSUMER_RETAIL,
    IT_SOFTWARE,
    MEDIA_ENTERTAINMENT,
    TRANSPORT_LOGISTICS,
    ENERGY_UTILITY,
    /** 일반 지주회사 (KSIC 64992 중 금융지주가 아닌 곳, 715 회사 본부) */
    HOLDING,
    /** 업종코드는 있으나 매핑 없음 */
    ETC
}
