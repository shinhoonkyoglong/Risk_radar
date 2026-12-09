package com.riskradar.common.price;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * 액면분할·병합·무상증자 보정 (간이 수정주가). 저장된 종가는 수정주가가 아니라서 1:5 액면분할이면
 * 시가총액은 그대로인데 종가만 −80%가 된다. 점수 엔진(3개월 주가 하락)과 주간 리포트(등락률)가 같은 기준을 쓴다.
 * <p>분할·병합으로 보는 날: 전 거래일 대비
 * <ol>
 *   <li>주식 수(시가총액 ÷ 종가)가 {@value #SHARE_COUNT_CHANGE_RATIO_TEXT}배 이상(또는 그 역수 이하) 바뀌고</li>
 *   <li>종가가 가격제한폭(±30%)을 넘게 움직였는데</li>
 *   <li>시가총액은 ±30% 안에서 이어지는 날</li>
 * </ol>
 * 유상증자·CB 전환은 주식 수가 늘어도 기준가가 이만큼 조정되지 않고(실제 하락은 그대로 잡음),
 * 인적분할은 시가총액도 함께 줄어 제외된다. 실제 데이터 140건으로 확인한 기준 (PR #18 리뷰).
 */
public final class SplitAdjustment {

    static final String SHARE_COUNT_CHANGE_RATIO_TEXT = "1.5";
    public static final BigDecimal SHARE_COUNT_CHANGE_RATIO = new BigDecimal(SHARE_COUNT_CHANGE_RATIO_TEXT);
    public static final BigDecimal DAILY_PRICE_LIMIT = new BigDecimal("0.30");
    private static final BigDecimal INVERSE_RATIO = BigDecimal.ONE.divide(SHARE_COUNT_CHANGE_RATIO, MathContext.DECIMAL64);

    private SplitAdjustment() {
    }

    /**
     * {@code prices[from]}의 종가를 {@code prices[to]} 시점 주식 수 기준으로 맞춘 값.
     * 그 사이 분할로 보이는 날마다 주식 수 배율로 나눈다. 분할이 없으면 원래 종가 그대로.
     *
     * @param prices 거래일 오름차순
     * @param from   기준(과거) 시세 위치
     * @param to     비교(최근) 시세 위치, {@code from} 이상
     */
    public static BigDecimal adjustedClose(List<? extends DailyPrice> prices, int from, int to) {
        BigDecimal base = prices.get(from).closePrice();
        for (int k = from + 1; k <= to; k++) {
            BigDecimal ratio = splitRatio(prices.get(k - 1), prices.get(k));
            if (ratio != null) {
                base = base.divide(ratio, MathContext.DECIMAL64);
            }
        }
        return base;
    }

    /** 전 거래일 대비 분할·병합으로 보이면 주식 수 배율 (1:5 분할이면 5, 10:1 병합이면 0.1), 아니면 null */
    public static BigDecimal splitRatio(DailyPrice prev, DailyPrice cur) {
        if (prev.marketCap() == null || cur.marketCap() == null || prev.marketCap().signum() <= 0
                || cur.marketCap().signum() <= 0 || prev.closePrice() == null || cur.closePrice() == null
                || prev.closePrice().signum() <= 0 || cur.closePrice().signum() <= 0) {
            return null;
        }
        BigDecimal ratio = cur.marketCap().multiply(prev.closePrice())
                .divide(prev.marketCap().multiply(cur.closePrice()), MathContext.DECIMAL64);
        boolean sharesJumped = ratio.compareTo(SHARE_COUNT_CHANGE_RATIO) >= 0 || ratio.compareTo(INVERSE_RATIO) <= 0;
        BigDecimal dailyMove = move(cur.closePrice(), prev.closePrice());
        BigDecimal capMove = move(cur.marketCap(), prev.marketCap());
        return sharesJumped && dailyMove.compareTo(DAILY_PRICE_LIMIT) > 0 && capMove.compareTo(DAILY_PRICE_LIMIT) <= 0
                ? ratio : null;
    }

    private static BigDecimal move(BigDecimal now, BigDecimal before) {
        return now.divide(before, MathContext.DECIMAL64).subtract(BigDecimal.ONE).abs();
    }
}
