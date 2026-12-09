package com.riskradar.api.memo;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.PageResponse;

/**
 * 기업 메모 (F215, docs/service-design.md 5-4). 항상 본인 메모만 읽고 바꾼다.
 * 남의 메모와 없는 메모는 구분하지 않고 {@link ErrorCode#MEMO_NOT_FOUND}.
 */
@Service
public class MemoService {

    public static final int MAX_LENGTH = 1000;
    static final int MAX_SIZE = 100;

    private static final RowMapper<CompanyMemo> MEMO = (rs, i) -> new CompanyMemo(rs.getLong("id"),
            rs.getString("corp_code"), rs.getString("content"), rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public MemoService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 이 기업의 내 메모. 최근 작성부터 */
    @Transactional(readOnly = true)
    public PageResponse<CompanyMemo> list(long memberId, String corpCode, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "page는 0 이상, size는 1~" + MAX_SIZE + "입니다.");
        }
        requireTarget(corpCode);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM company_memo WHERE member_id = ? AND corp_code = ?",
                Long.class, memberId, corpCode);
        List<CompanyMemo> content = jdbc.query("""
                SELECT id, corp_code, content, created_at, updated_at FROM company_memo
                WHERE member_id = ? AND corp_code = ?
                ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?
                """, MEMO, memberId, corpCode, size, (long) page * size);
        return new PageResponse<>(content, page, size, total == null ? 0 : total);
    }

    @Transactional
    public CompanyMemo create(long memberId, String corpCode, String content) {
        String text = normalize(content);
        requireTarget(corpCode);
        LocalDateTime now = now();
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO company_memo (member_id, corp_code, content, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, memberId);
            ps.setString(2, corpCode);
            ps.setString(3, text);
            ps.setObject(4, now);
            ps.setObject(5, now);
            return ps;
        }, key);
        return new CompanyMemo(key.getKeyAs(Number.class).longValue(), corpCode, text, now, now);
    }

    @Transactional
    public CompanyMemo update(long memberId, long id, String content) {
        String text = normalize(content);
        int updated = jdbc.update("UPDATE company_memo SET content = ?, updated_at = ? WHERE id = ? AND member_id = ?",
                text, now(), id, memberId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.MEMO_NOT_FOUND);
        }
        return jdbc.queryForObject(
                "SELECT id, corp_code, content, created_at, updated_at FROM company_memo WHERE id = ?", MEMO, id);
    }

    @Transactional
    public void delete(long memberId, long id) {
        if (jdbc.update("DELETE FROM company_memo WHERE id = ? AND member_id = ?", id, memberId) == 0) {
            throw new BusinessException(ErrorCode.MEMO_NOT_FOUND);
        }
    }

    /** 탈퇴 때 부른다 (회원 행은 남으므로 FK CASCADE로는 지워지지 않음) */
    @Transactional
    public void removeAll(long memberId) {
        jdbc.update("DELETE FROM company_memo WHERE member_id = ?", memberId);
    }

    /** 대상 기업이 아니면 404 (기업 상세와 같은 기준) */
    private void requireTarget(String corpCode) {
        Integer target = jdbc.query("SELECT 1 FROM company WHERE corp_code = ? AND is_target = TRUE",
                rs -> rs.next() ? 1 : null, corpCode);
        if (target == null) {
            throw new BusinessException(ErrorCode.COMPANY_NOT_FOUND);
        }
    }

    private static String normalize(String content) {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty() || text.length() > MAX_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "메모는 1~" + MAX_LENGTH + "자로 적어 주세요.");
        }
        return text;
    }

    /** DATETIME은 초까지라 응답 값과 저장 값이 같도록 자른다 */
    private static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    }
}
