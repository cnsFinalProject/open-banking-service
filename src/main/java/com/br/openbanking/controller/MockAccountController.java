package com.br.openbanking.controller;

import com.br.openbanking.dto.AccountLinkRequest;
import com.br.openbanking.dto.AccountLinkResponse;
import com.br.openbanking.service.AccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

// 금결원에 없는 모의 전용 주소(실제로는 금결원 계좌 등록 화면). local · dev가 아니면 빈이 없어 404다
@RestController
@Profile({"local", "dev"})
@RequiredArgsConstructor
public class MockAccountController {

	private final AccountService accountService;

	// INT-OB-04 모의 계좌 연결
	@PostMapping("/mock/accounts")
	public AccountLinkResponse link(@Valid @RequestBody AccountLinkRequest request) {
		return accountService.link(request.userSeqNo(), request.bankCodeStd());
	}

	// 예외 메시지에 요청 값 · 본문 조각이 들어갈 수 있어 예외를 받지도 남기지도 않는다
	@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public AccountLinkResponse badRequest() {
		return AccountLinkResponse.rejected(null, "요청 본문이 올바르지 않습니다.", null);
	}

	// 은행 호출 실패 503 · 500을 본문 없이 준다(잔액조회와 같음)
	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<Void> statusOnly(ResponseStatusException e) {
		return ResponseEntity.status(e.getStatusCode()).build();
	}

}
