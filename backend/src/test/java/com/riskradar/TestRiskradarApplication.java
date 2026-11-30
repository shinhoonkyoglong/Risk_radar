package com.riskradar;

import org.springframework.boot.SpringApplication;

public class TestRiskradarApplication {

	public static void main(String[] args) {
		SpringApplication.from(RiskradarApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
