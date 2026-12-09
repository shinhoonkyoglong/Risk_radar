package com.riskradar;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.riskradar.common.config.SchedulingConfig;

/** 전체 컨텍스트 + Flyway 마이그레이션이 실제 MySQL에서 올라가는지 확인한다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class RiskradarApplicationTests {

	@Autowired
	JdbcTemplate jdbcTemplate;

	@Autowired
	org.springframework.context.ApplicationContext context;

	@Test
	void contextLoads() {
	}

	@Test
	void flywayCreatesBatchMetadataTables() {
		Integer count = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'BATCH_JOB_INSTANCE'",
				Integer.class);
		assertThat(count).isEqualTo(1);
	}

	@Test
	void databaseSessionUsesKst() {
		String offset = jdbcTemplate.queryForObject("SELECT TIME_FORMAT(TIMEDIFF(NOW(), UTC_TIMESTAMP()), '%H:%i')",
				String.class);
		assertThat(offset).isEqualTo("09:00");
	}

	@Test
	void schedulerIsOffInTestProfile() {
		assertThat(context.getBeanNamesForType(SchedulingConfig.class)).isEmpty();
	}

}
