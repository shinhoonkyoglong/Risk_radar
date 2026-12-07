package com.riskradar.classifier;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 분류 규칙 관리 (F214, 합의서 4-2·9장). 규칙은 지우지 않고 끈다 (지난 이벤트의 {@code rule_id}가 가리키므로).
 * <ul>
 *   <li>키워드는 분류기와 같은 방식(공백·가운뎃점 제거)으로 정리해 저장한다. 같은 키워드는 하나로</li>
 *   <li>바꾼 규칙은 다음 분류부터 쓰인다. 지난 공시에 반영하려면 재분류를 따로 실행한다 (자동 재분류 안 함)</li>
 *   <li>{@link #preview}: 저장하기 전에 최근 공시에 돌려 보고 어떤 공시가 걸리는지 보여 준다</li>
 * </ul>
 */
@Service
public class ClassificationRuleService {

    static final int MAX_NAME = 100;
    /** 키워드 JSON 컬럼 길이 */
    static final int MAX_KEYWORDS_JSON = 500;
    static final int MAX_PRIORITY = 1000;
    static final int PREVIEW_DAYS = 365;
    static final int PREVIEW_SAMPLES = 30;

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public ClassificationRuleService(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 우선순위 높은 순, 같으면 id 순 (분류기가 적용하는 순서) */
    @Transactional(readOnly = true)
    public List<RuleView> list() {
        return jdbc.query(SELECT + " ORDER BY r.priority DESC, r.id", rowMapper);
    }

    @Transactional
    public RuleView create(RuleRequest request, long adminId) {
        Normalized n = normalize(request);
        LocalDateTime now = LocalDateTime.now();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO classification_rule (name, include_keywords, exclude_keywords, filer_condition, event_type,
                        severity, priority, enabled, created_at, updated_at, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, n.name());
            ps.setString(2, n.includeJson());
            ps.setString(3, n.excludeJson());
            ps.setString(4, request.filerCondition().name());
            ps.setString(5, request.eventType().name());
            ps.setString(6, request.severity().name());
            ps.setInt(7, request.priority());
            ps.setBoolean(8, request.enabled());
            ps.setObject(9, now);
            ps.setObject(10, now);
            ps.setLong(11, adminId);
            return ps;
        }, key);
        return get(key.getKey().longValue());
    }

    @Transactional
    public RuleView update(long id, RuleRequest request, long adminId) {
        Normalized n = normalize(request);
        int updated = jdbc.update("""
                UPDATE classification_rule
                SET name = ?, include_keywords = ?, exclude_keywords = ?, filer_condition = ?, event_type = ?, severity = ?,
                    priority = ?, enabled = ?, updated_at = ?, updated_by = ?
                WHERE id = ?
                """, n.name(), n.includeJson(), n.excludeJson(), request.filerCondition().name(),
                request.eventType().name(), request.severity().name(), request.priority(), request.enabled(),
                LocalDateTime.now(), adminId, id);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CLASSIFICATION_RULE_NOT_FOUND);
        }
        return get(id);
    }

    /**
     * 저장하기 전 미리 보기: 최근 {@value #PREVIEW_DAYS}일 공시 중 이 규칙 하나에 걸리는 공시.
     * 분류기와 같은 방식으로 비교하되, 철회 공시와 정정명령은 분류기가 따로 처리하므로 뺀다.
     * 다른 규칙의 우선순위는 따지지 않는다 (지금 분류된 유형을 같이 보여 준다)
     */
    @Transactional(readOnly = true)
    public Preview preview(RuleRequest request) {
        Normalized n = normalize(request);
        ClassificationRule rule = new ClassificationRule(0, n.name(), n.include(), n.exclude(), request.filerCondition(),
                request.eventType(), request.severity(), request.priority());
        LocalDate since = LocalDate.now().minusDays(PREVIEW_DAYS);
        int[] scanned = {0};
        int[] matched = {0};
        List<PreviewItem> samples = new ArrayList<>();
        jdbc.query("""
                SELECT s.rcept_no, s.corp_code, c.corp_name, s.report_name, s.title_normalized, s.is_exchange, s.rcept_date,
                       e.event_type, e.status
                FROM disclosure_staging s
                LEFT JOIN company c ON c.corp_code = s.corp_code
                LEFT JOIN risk_event e ON e.rcept_no = s.rcept_no
                WHERE s.rcept_date >= ?
                ORDER BY s.rcept_no DESC
                """, rs -> {
                    scanned[0]++;
                    boolean exchange = rs.getBoolean("is_exchange");
                    TitleText.Split title = TitleText.split(rs.getString("title_normalized"));
                    if (title.body().startsWith(EventClassifier.CORRECTION_ORDER)
                            || (!exchange && title.body().contains(EventClassifier.WITHDRAWAL_WORD))
                            || !rule.matches(title.body(), exchange)) {
                        return;
                    }
                    matched[0]++;
                    if (samples.size() < PREVIEW_SAMPLES) {
                        String type = rs.getString("event_type");
                        samples.add(new PreviewItem(rs.getString("rcept_no"), rs.getString("corp_code"),
                                rs.getString("corp_name"), rs.getString("report_name"), exchange,
                                rs.getObject("rcept_date", LocalDate.class),
                                type == null ? null : EventType.valueOf(type), rs.getString("status")));
                    }
                }, since);
        return new Preview(since, scanned[0], matched[0], samples);
    }

    private RuleView get(long id) {
        return jdbc.query(SELECT + " WHERE r.id = ?", rowMapper, id).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.CLASSIFICATION_RULE_NOT_FOUND));
    }

    /** 키워드 정리·검사. 정리한 결과로 저장하므로 화면에 보이는 값도 정리된 값이다 */
    private Normalized normalize(RuleRequest r) {
        if (r.filerCondition() == null || r.eventType() == null || r.severity() == null) {
            throw invalid("제출인 조건, 이벤트 유형, 심각도를 골라 주세요.");
        }
        String name = r.name() == null ? "" : r.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw invalid("규칙 이름은 1~" + MAX_NAME + "자입니다.");
        }
        if (r.priority() < 0 || r.priority() > MAX_PRIORITY) {
            throw invalid("우선순위는 0~" + MAX_PRIORITY + "입니다.");
        }
        List<String> include = keywords(r.includeKeywords());
        List<String> exclude = keywords(r.excludeKeywords());
        if (include.isEmpty()) {
            throw invalid("포함 키워드를 하나 이상 넣어 주세요. (공백·가운뎃점만으로는 안 됩니다)");
        }
        String includeJson = json.writeValueAsString(include);
        String excludeJson = exclude.isEmpty() ? null : json.writeValueAsString(exclude);
        if (includeJson.length() > MAX_KEYWORDS_JSON || (excludeJson != null && excludeJson.length() > MAX_KEYWORDS_JSON)) {
            throw invalid("키워드가 너무 많거나 깁니다. 포함·제외 키워드는 각각 " + MAX_KEYWORDS_JSON + "자까지입니다.");
        }
        return new Normalized(name, include, exclude, includeJson, excludeJson);
    }

    private static List<String> keywords(List<String> values) {
        if (values == null) {
            return List.of();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : values) {
            String compact = TitleText.compact(value);
            if (!compact.isEmpty()) {
                result.add(compact);
            }
        }
        return List.copyOf(result);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.INVALID_REQUEST, message);
    }

    private static final String SELECT = """
            SELECT r.id, r.name, r.include_keywords, r.exclude_keywords, r.filer_condition, r.event_type, r.severity,
                   r.priority, r.enabled, r.updated_at, m.nickname AS updated_by_name
            FROM classification_rule r
            LEFT JOIN member m ON m.id = r.updated_by
            """;

    private final RowMapper<RuleView> rowMapper = (rs, i) -> new RuleView(
            rs.getLong("id"),
            rs.getString("name"),
            parse(rs.getString("include_keywords")),
            parse(rs.getString("exclude_keywords")),
            FilerCondition.valueOf(rs.getString("filer_condition")),
            EventType.valueOf(rs.getString("event_type")),
            Severity.valueOf(rs.getString("severity")),
            rs.getInt("priority"),
            rs.getBoolean("enabled"),
            rs.getObject("updated_at", LocalDateTime.class),
            rs.getString("updated_by_name"));

    private List<String> parse(String value) {
        return value == null || value.isBlank() ? List.of() : json.readValue(value, STRING_LIST);
    }

    private record Normalized(String name, List<String> include, List<String> exclude, String includeJson,
            String excludeJson) {
    }

    /**
     * 규칙 추가·수정 요청. 키워드는 공백·가운뎃점을 지우고 저장한다.
     *
     * @param includeKeywords 모두 포함해야 일치 (AND)
     * @param excludeKeywords 하나라도 포함되면 불일치 (OR)
     * @param priority        0~1000, 클수록 우선
     */
    public record RuleRequest(String name, List<String> includeKeywords, List<String> excludeKeywords,
            FilerCondition filerCondition, EventType eventType, Severity severity, int priority, boolean enabled) {
    }

    /** @param updatedBy 마지막으로 고친 관리자 닉네임 (초기 규칙이거나 탈퇴했으면 null) */
    public record RuleView(long id, String name, List<String> includeKeywords, List<String> excludeKeywords,
            FilerCondition filerCondition, EventType eventType, Severity severity, int priority, boolean enabled,
            LocalDateTime updatedAt, String updatedBy) {
    }

    /**
     * @param since   이 날부터의 공시를 봤다
     * @param scanned 본 공시 수
     * @param matched 이 규칙에 걸린 공시 수
     * @param samples 걸린 공시 최근 것부터 최대 {@value #PREVIEW_SAMPLES}개
     */
    public record Preview(LocalDate since, int scanned, int matched, List<PreviewItem> samples) {
    }

    /**
     * @param currentEventType 지금 분류된 유형 (이벤트가 아니면 null)
     * @param currentStatus    지금 이벤트 상태 (이벤트가 아니면 null)
     */
    public record PreviewItem(String rceptNo, String corpCode, String corpName, String title, boolean exchange,
            LocalDate rceptDate, EventType currentEventType, String currentStatus) {
    }
}
