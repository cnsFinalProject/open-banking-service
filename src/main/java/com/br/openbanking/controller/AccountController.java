package com.br.openbanking.controller;

import com.br.openbanking.dto.AccountBalanceResponse;
import com.br.openbanking.dto.AccountTransactionListResponse;
import com.br.openbanking.service.AccountService;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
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

	// INT-OB-08 거래내역조회(금결원 명세 v2.2.1 2.3.2). 전체(A) · 일자 기준(D) · 최신순(D)만 받고 나머지 값은 400이다
	// befor_inquiry_trace_info는 앞 응답에서 받은 값을 그대로 돌려받아 다음 쪽을 준다. 첫 쪽이면 파라미터가 오지 않는다
	@GetMapping("/v2.0/account/transaction_list/fin_num")
	public AccountTransactionListResponse transactionList(
			@RequestParam("bank_tran_id") @Pattern(regexp = "[A-Za-z0-9]{20}") String bankTranId,
			@RequestParam("fintech_use_num") @Pattern(regexp = "[A-Za-z0-9]{24}") String fintechUseNum,
			@RequestParam("inquiry_type") @Pattern(regexp = "A") String inquiryType,
			@RequestParam("inquiry_base") @Pattern(regexp = "D") String inquiryBase,
			@RequestParam("from_date") @Pattern(regexp = "[0-9]{8}") String fromDate,
			@RequestParam("to_date") @Pattern(regexp = "[0-9]{8}") String toDate,
			@RequestParam("sort_order") @Pattern(regexp = "D") String sortOrder,
			@RequestParam("tran_dtime") @Pattern(regexp = "[0-9]{14}") String tranDtime,
			@RequestParam(name = "befor_inquiry_trace_info", defaultValue = "") @Pattern(regexp = "[0-9]{0,18}") String trace) {
		return accountService.getTransactions(bankTranId, fintechUseNum,
				LocalDate.parse(fromDate, DateTimeFormatter.BASIC_ISO_DATE),
				LocalDate.parse(toDate, DateTimeFormatter.BASIC_ISO_DATE), trace.isEmpty() ? null : Long.valueOf(trace));
	}

	// 파라미터 오류 400(형식 오류 예외도 ResponseStatusException이다) · 은행 호출 실패 503 · 500을 본문 없이 준다
	@ExceptionHandler({ResponseStatusException.class, MissingServletRequestParameterException.class})
	public ResponseEntity<Void> statusOnly(ErrorResponse e) {
		return ResponseEntity.status(e.getStatusCode()).build();
	}

	// 달력에 없는 날짜(예: 20261301)
	@ExceptionHandler(DateTimeParseException.class)
	public ResponseEntity<Void> badDate() {
		return ResponseEntity.badRequest().build();
	}

}
