package com.riskradar.api.portfolio;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.api.company.CompanyQueryService;
import com.riskradar.api.company.CompanyQueryService.CompanyFilter;
import com.riskradar.api.company.CompanySort;
import com.riskradar.api.company.CompanySummary;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * 담당 기업 (F104, 합의서 7장). 대상 기업({@code is_target})만, 회원당 {@value #MAX_COMPANIES}곳까지.
 * 추가·삭제는 여러 번 불러도 결과가 같다 (이미 있으면 그대로, 없으면 그대로).
 */
@Service
public class PortfolioService {

    public static final int MAX_COMPANIES = 50;

    private final JdbcTemplate jdbc;
    private final CompanyQueryService companyQueryService;

    public PortfolioService(JdbcTemplate jdbc, CompanyQueryService companyQueryService) {
        this.jdbc = jdbc;
        this.companyQueryService = companyQueryService;
    }

    @Transactional(readOnly = true)
    public List<CompanySummary> list(long memberId) {
        return companyQueryService.search(memberId, CompanyFilter.mineOnly(), CompanySort.NAME, 0, MAX_COMPANIES)
                .content();
    }

    @Transactional
    public void add(long memberId, String corpCode) {
        Integer target = jdbc.query("SELECT 1 FROM company WHERE corp_code = ? AND is_target = TRUE",
                rs -> rs.next() ? 1 : null, corpCode);
        if (target == null) {
            throw new BusinessException(ErrorCode.COMPANY_NOT_FOUND);
        }
        // 같은 회원의 동시 추가가 50곳 검사를 함께 통과하지 않도록 회원 행을 잠근다
        jdbc.query("SELECT id FROM member WHERE id = ? FOR UPDATE", rs -> null, memberId);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM member_portfolio WHERE member_id = ?",
                Integer.class, memberId);
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_portfolio WHERE member_id = ? AND corp_code = ?", Integer.class, memberId,
                corpCode);
        if (exists != null && exists > 0) {
            return;
        }
        if (count != null && count >= MAX_COMPANIES) {
            throw new BusinessException(ErrorCode.PORTFOLIO_LIMIT_EXCEEDED);
        }
        jdbc.update("INSERT INTO member_portfolio (member_id, corp_code, created_at) VALUES (?, ?, ?)", memberId,
                corpCode, LocalDateTime.now());
    }

    @Transactional
    public void remove(long memberId, String corpCode) {
        jdbc.update("DELETE FROM member_portfolio WHERE member_id = ? AND corp_code = ?", memberId, corpCode);
    }

    /** 탈퇴 때 부른다 (회원 행은 남으므로 FK CASCADE로는 지워지지 않음) */
    @Transactional
    public void removeAll(long memberId) {
        jdbc.update("DELETE FROM member_portfolio WHERE member_id = ?", memberId);
    }
}
