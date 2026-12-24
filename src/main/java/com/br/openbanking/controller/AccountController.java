package com.br.openbanking.controller;

import com.br.openbanking.dto.AccountBalanceResponse;
import com.br.openbanking.service.AccountService;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class AccountController {

	private final AccountService accountService;

	// 잔액조회(금결원 명세 v2.2.1 2.3.1). tran_dtime은 필수 칸이라 형식만 본다
	@GetMapping("/v2.0/account/balance/fin_num")
	public AccountBalanceResponse balance(
			@RequestParam("bank_tran_id") @Pattern(regexp = "[A-Za-z0-9]{20}") String bankTranId,
			@RequestParam("fintech_use_num") @Pattern(regexp = "[A-Za-z0-9]{24}") String fintechUseNum,
			@RequestParam("tran_dtime") @Pattern(regexp = "[0-9]{14}") String tranDtime) {
		return accountService.getBalance(bankTranId, fintechUseNum);
	}

	// 파라미터 오류 400(형식 오류 예외도 ResponseStatusException이다) · 은행 호출 실패 503 · 500을 본문 없이 준다
	@ExceptionHandler({ResponseStatusException.class, MissingServletRequestParameterException.class})
	public ResponseEntity<Void> statusOnly(ErrorResponse e) {
		return ResponseEntity.status(e.getStatusCode()).build();
	}

}
