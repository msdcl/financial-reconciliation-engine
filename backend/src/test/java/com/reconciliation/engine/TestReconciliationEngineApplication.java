package com.reconciliation.engine;

import org.springframework.boot.SpringApplication;

public class TestReconciliationEngineApplication {

	public static void main(String[] args) {
		SpringApplication.from(ReconciliationEngineApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
