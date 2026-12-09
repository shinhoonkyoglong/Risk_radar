package com.riskradar.common.price;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 하루 시세 (stock_price_daily 한 행). {@link SplitAdjustment}가 읽는 값만 둔다.
 * 점수 엔진의 {@code ScoreInputs.Price}와 서비스의 주가 조회 결과가 함께 구현한다.
 */
public interface DailyPrice {

    LocalDate tradeDate();

    /** 저장된 종가 (수정주가 아님) */
    BigDecimal closePrice();

    /** 시가총액. 없으면 null (분할 판단을 하지 않음) */
    BigDecimal marketCap();
}
