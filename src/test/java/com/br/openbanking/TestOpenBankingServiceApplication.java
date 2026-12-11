package com.br.openbanking;

import org.springframework.boot.SpringApplication;

public class TestOpenBankingServiceApplication {

	public static void main(String[] args) {
		SpringApplication.from(OpenBankingServiceApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
