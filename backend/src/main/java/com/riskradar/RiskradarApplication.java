package com.riskradar;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RiskradarApplication {

	public static void main(String[] args) {
		// 시간대 고정 (합의서 11장): JVM 기본 시간대를 KST로
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
		SpringApplication.run(RiskradarApplication.class, args);
	}

}
