package com.riskradar.api.notification;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.common.code.NotificationType;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.PageResponse;

/** 알림 조회·읽음 처리 (F211). 항상 본인 알림만. */
@Service
public class NotificationService {

    static final int MAX_SIZE = 100;

    private final JdbcTemplate jdbc;

    public NotificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 최근 알림부터 */
    @Transactional(readOnly = true)
    public PageResponse<Notification> list(long memberId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "page는 0 이상, size는 1~" + MAX_SIZE + "입니다.");
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE member_id = ?", Long.class, memberId);
        List<Notification> content = jdbc.query("""
                SELECT id, type, corp_code, title, read_at, created_at FROM notification
                WHERE member_id = ? ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?
                """, (rs, i) -> new Notification(rs.getLong("id"), NotificationType.valueOf(rs.getString("type")),
                rs.getString("corp_code"), rs.getString("title"), rs.getObject("read_at") != null,
                rs.getObject("created_at", LocalDateTime.class)), memberId, size, (long) page * size);
        return new PageResponse<>(content, page, size, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public long unreadCount(long memberId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE member_id = ? AND read_at IS NULL",
                Long.class, memberId);
        return count == null ? 0 : count;
    }

    /** 이미 읽은 알림이면 처음 읽은 시각을 그대로 둔다 */
    @Transactional
    public void read(long memberId, long id) {
        Integer mine = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE id = ? AND member_id = ?",
                Integer.class, id, memberId);
        if (mine == null || mine == 0) {
            throw new BusinessException(ErrorCode.NOTIFICATION_NOT_FOUND);
        }
        jdbc.update("UPDATE notification SET read_at = ? WHERE id = ? AND read_at IS NULL", LocalDateTime.now(), id);
    }

    /** 탈퇴 때 부른다 */
    @Transactional
    public void removeAll(long memberId) {
        jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
    }
}
