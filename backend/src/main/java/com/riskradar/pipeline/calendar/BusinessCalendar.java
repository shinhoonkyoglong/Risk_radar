package com.riskradar.pipeline.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 영업일 판단 (합의서 10장). 주말은 코드에서, 공휴일·연말 휴장은 {@code market_holiday} 테이블로 판단한다.
 */
@Component
public class BusinessCalendar {

    private final JdbcTemplate jdbc;

    public BusinessCalendar(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** from~to(양끝 포함) 중 영업일, 오래된 순 */
    public List<LocalDate> businessDays(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return List.of();
        }
        Set<LocalDate> holidays = holidays(from, to);
        return from.datesUntil(to.plusDays(1))
                .filter(d -> isWeekday(d) && !holidays.contains(d))
                .toList();
    }

    public boolean isBusinessDay(LocalDate date) {
        return !businessDays(date, date).isEmpty();
    }

    /** date보다 앞선 가장 가까운 영업일 */
    public LocalDate previousBusinessDay(LocalDate date) {
        List<LocalDate> days = businessDays(date.minusDays(20), date.minusDays(1));
        return days.isEmpty() ? date.minusDays(1) : days.get(days.size() - 1);
    }

    private Set<LocalDate> holidays(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT holiday_date FROM market_holiday WHERE holiday_date BETWEEN ? AND ?",
                LocalDate.class, from, to));
    }

    static boolean isWeekday(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
    }
}
