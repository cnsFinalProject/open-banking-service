package com.br.openbanking.controller;

import com.br.openbanking.dto.BankStatusResponse;
import com.br.openbanking.service.BankService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class BankController {

	private final BankService bankService;

	// INT-OB-05 참가은행 상태조회(금결원 명세 v2.2.1 2.6.1, F-TR-19 · F-TR-23)
	@GetMapping("/v2.0/bank/status")
	public BankStatusResponse status() {
		return bankService.getStatuses();
	}

}
