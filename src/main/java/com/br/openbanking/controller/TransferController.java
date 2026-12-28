package com.br.openbanking.controller;

import com.br.openbanking.dto.TransferDepositRequest;
import com.br.openbanking.dto.TransferDepositResponse;
import com.br.openbanking.dto.TransferResultRequest;
import com.br.openbanking.dto.TransferResultResponse;
import com.br.openbanking.dto.TransferWithdrawRequest;
import com.br.openbanking.dto.TransferWithdrawResponse;
import com.br.openbanking.service.TransferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class TransferController {

	// 장애 시연(F-TR-21). local · dev에서만 보고 그 밖에서는 무시한다. 이체에만 있고 결과조회에는 없다
	private static final String MOCK_FAULT = "X-Mock-Fault";

	private final TransferService transferService;

	// INT-OB-01 출금이체
	@PostMapping("/v2.0/transfer/withdraw/fin_num")
	public TransferWithdrawResponse withdraw(@Valid @RequestBody TransferWithdrawRequest request,
			@RequestHeader(name = MOCK_FAULT, required = false) String mockFault) {
		return transferService.withdraw(request, mockFault);
	}

	// INT-OB-02 입금이체. 입금과 반환이 함께 쓴다
	@PostMapping("/v2.0/transfer/deposit/fin_num")
	public TransferDepositResponse deposit(@Valid @RequestBody TransferDepositRequest request,
			@RequestHeader(name = MOCK_FAULT, required = false) String mockFault) {
		return transferService.deposit(request, mockFault);
	}

	// INT-OB-03 이체결과조회. 접수한 적 없는 번호는 닫는다(813)
	@PostMapping("/v2.0/transfer/result")
	public TransferResultResponse inquireResult(@Valid @RequestBody TransferResultRequest request) {
		return transferService.inquireResult(request);
	}

	// 예외 메시지에 요청 값(이름 · 적요)이나 본문 조각이 들어갈 수 있어 예외를 받지도 남기지도 않는다
	@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public void badRequest() {
	}

	// 모르는 장애 이름 400 · 잠금 대기 초과 503 · 은행 설정 오류 500을 본문 없이 준다(잔액조회와 같음)
	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<Void> statusOnly(ResponseStatusException e) {
		return ResponseEntity.status(e.getStatusCode()).build();
	}

}
