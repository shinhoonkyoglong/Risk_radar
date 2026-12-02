package com.riskradar.pipeline.company;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.Market;
import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.client.DartClient;
import com.riskradar.pipeline.client.DartClient.DartCompany;
import com.riskradar.pipeline.client.StockPriceClient;
import com.riskradar.pipeline.client.StockPriceClient.StockPrice;
import com.riskradar.pipeline.company.IndustryResolver.Industry;
import com.riskradar.pipeline.company.TargetCompanies.TargetCompany;

import lombok.extern.slf4j.Slf4j;

/**
 * 기업 마스터 (COMPANY_MASTER Job). {@code target_companies.csv}의 기업을 DART 기업개황으로 채워 {@code company}에 upsert.
 * <ul>
 *   <li>CSV에 있는 기업만 {@code is_target = TRUE}, 빠진 기업은 FALSE로 내린다 (7장)</li>
 *   <li>기업명은 DART 현재 이름, 시장은 DART 법인구분(Y/K). 상장폐지 기업은 DART가 E로 주므로 주가 이력의 시장을 쓴다</li>
 *   <li>상장폐지 기업의 {@code delisted_date} = 주가 이력의 마지막 거래일 다음 날 (이 날부터 주가·점수 없음)</li>
 *   <li>업종명·묶음은 {@link IndustryResolver} (7-1)</li>
 *   <li>{@code fs_div}는 재무 수집 Job이 정한다. 여기서는 건드리지 않는다 (5-2)</li>
 * </ul>
 */
@Slf4j
@Service
public class CompanyMasterService {

    /** 주가 데이터 시작 (금융위 API, 13장) */
    static final LocalDate PRICE_HISTORY_FROM = LocalDate.of(2020, 1, 1);

    private final TargetCompanies targetCompanies;
    private final DartClient dartClient;
    private final StockPriceClient stockPriceClient;
    private final IndustryResolver industryResolver;
    private final NamedParameterJdbcTemplate jdbc;

    public CompanyMasterService(TargetCompanies targetCompanies, DartClient dartClient,
            StockPriceClient stockPriceClient, IndustryResolver industryResolver, NamedParameterJdbcTemplate jdbc) {
        this.targetCompanies = targetCompanies;
        this.dartClient = dartClient;
        this.stockPriceClient = stockPriceClient;
        this.industryResolver = industryResolver;
        this.jdbc = jdbc;
    }

    public JobResult run() {
        List<TargetCompany> targets = targetCompanies.load();
        JobResult.Builder result = new JobResult.Builder().read(targets.size());
        if (!industryResolver.hasKsicTable()) {
            result.warn(IndustryResolver.KSIC_PATH + " 없음: 업종명(industry_name)은 모두 NULL");
        }
        for (TargetCompany target : targets) {
            try {
                Optional<CompanyRow> row = build(target, result);
                if (row.isPresent()) {
                    upsert(row.get());
                    result.written(1);
                }
            } catch (PipelineException e) {
                // 한도 초과·키 오류는 다음 기업도 똑같이 실패하므로 Job을 멈춘다
                if (e.getMessage().contains(" 020 ") || e.getMessage().contains("KEY가 비어")) {
                    throw e;
                }
                log.warn("기업 마스터 실패 {}: {}", target.corpCode(), e.getMessage());
                result.failed(target.corpCode() + " " + e.getMessage());
            }
        }
        int untargeted = untargetOthers(targets);
        if (untargeted > 0) {
            result.warn("CSV에서 빠진 기업 " + untargeted + "곳 is_target=FALSE");
        }
        return result.build();
    }

    private Optional<CompanyRow> build(TargetCompany target, JobResult.Builder result) {
        Optional<DartCompany> found = dartClient.company(target.corpCode());
        if (found.isEmpty()) {
            result.failed(target.corpCode() + " DART에 없음");
            return Optional.empty();
        }
        DartCompany dart = found.get();
        String stockCode = dart.stockCode() != null ? dart.stockCode() : target.stockCode();

        Market market = marketOf(dart.corpCls());
        LocalDate delistedDate = null;
        if (target.listingStatus() == ListingStatus.DELISTED || market == null) {
            List<StockPrice> history = stockPriceClient.history(stockCode, PRICE_HISTORY_FROM, LocalDate.now());
            Optional<StockPrice> last = history.stream().max(Comparator.comparing(StockPrice::tradeDate));
            if (last.isEmpty()) {
                result.failed(target.corpCode() + " 주가 이력 없음 (" + stockCode + ")");
                return Optional.empty();
            }
            if (market == null) {
                market = marketOf(last.get().market());
            }
            if (target.listingStatus() == ListingStatus.DELISTED) {
                delistedDate = last.get().tradeDate().plusDays(1);
            }
        }
        if (market == null) {
            result.failed(target.corpCode() + " 시장 판단 불가 (corp_cls=" + dart.corpCls() + ")");
            return Optional.empty();
        }

        Industry industry = industryResolver.resolve(dart.indutyCode());
        if (industry.warning() != null) {
            result.warn(target.corpCode() + " " + industry.warning());
        }
        return Optional.of(new CompanyRow(target.corpCode(), stockCode, dart.corpName(), market,
                dart.indutyCode(), industry.name(), industry.group() == null ? null : industry.group().name(),
                target.listingStatus(), delistedDate));
    }

    static Market marketOf(String code) {
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "Y", "KOSPI" -> Market.KOSPI;
            case "K", "KOSDAQ" -> Market.KOSDAQ;
            default -> null;
        };
    }

    private void upsert(CompanyRow row) {
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, industry_code, industry_name,
                                     industry_group, listing_status, delisted_date, is_target, updated_at)
                VALUES (:corpCode, :stockCode, :corpName, :market, :industryCode, :industryName,
                        :industryGroup, :listingStatus, :delistedDate, TRUE, NOW()) AS new
                ON DUPLICATE KEY UPDATE
                    stock_code = new.stock_code, corp_name = new.corp_name, market = new.market,
                    industry_code = new.industry_code, industry_name = new.industry_name,
                    industry_group = new.industry_group, listing_status = new.listing_status,
                    delisted_date = new.delisted_date, is_target = TRUE, updated_at = NOW()
                """, new MapSqlParameterSource()
                .addValue("corpCode", row.corpCode())
                .addValue("stockCode", row.stockCode())
                .addValue("corpName", row.corpName())
                .addValue("market", row.market().name())
                .addValue("industryCode", row.industryCode())
                .addValue("industryName", row.industryName())
                .addValue("industryGroup", row.industryGroup())
                .addValue("listingStatus", row.listingStatus().name())
                .addValue("delistedDate", row.delistedDate()));
    }

    private int untargetOthers(List<TargetCompany> targets) {
        return jdbc.update("UPDATE company SET is_target = FALSE, updated_at = NOW() "
                + "WHERE is_target AND corp_code NOT IN (:codes)",
                new MapSqlParameterSource("codes", targets.stream().map(TargetCompany::corpCode).toList()));
    }

    record CompanyRow(String corpCode, String stockCode, String corpName, Market market, String industryCode,
            String industryName, String industryGroup, ListingStatus listingStatus, LocalDate delistedDate) {
    }
}
