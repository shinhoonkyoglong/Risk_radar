package com.riskradar;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 통합 테스트용 MySQL. compose.yaml 과 같은 버전을 쓴다. Docker가 실행 중이어야 한다. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	MySQLContainer mysqlContainer() {
		return new MySQLContainer(DockerImageName.parse("mysql:8.4"))
				.withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci",
						"--default-time-zone=+09:00");
	}

}
