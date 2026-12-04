package com.riskradar.api.notification;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 알림 설정 조회·변경 (F104). 행이 없으면 {@link NotificationSetting#DEFAULT}. */
@Service
public class NotificationSettingService {

    private final JdbcTemplate jdbc;

    public NotificationSettingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public NotificationSetting get(long memberId) {
        return jdbc.query("SELECT grade_down_enabled, high_event_enabled FROM notification_setting WHERE member_id = ?",
                rs -> rs.next()
                        ? new NotificationSetting(rs.getBoolean("grade_down_enabled"), rs.getBoolean("high_event_enabled"))
                        : NotificationSetting.DEFAULT,
                memberId);
    }

    @Transactional
    public NotificationSetting update(long memberId, NotificationSetting setting) {
        jdbc.update("""
                INSERT INTO notification_setting (member_id, grade_down_enabled, high_event_enabled, updated_at)
                VALUES (?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE grade_down_enabled = new.grade_down_enabled,
                    high_event_enabled = new.high_event_enabled, updated_at = new.updated_at
                """, memberId, setting.gradeDownEnabled(), setting.highEventEnabled(), LocalDateTime.now());
        return setting;
    }

    /** 탈퇴 때 부른다 */
    @Transactional
    public void remove(long memberId) {
        jdbc.update("DELETE FROM notification_setting WHERE member_id = ?", memberId);
    }
}
