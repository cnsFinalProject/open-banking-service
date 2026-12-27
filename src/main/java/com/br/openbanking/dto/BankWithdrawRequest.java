package com.br.openbanking.dto;

// 모의 은행 출금 요청. 적요는 고객 줄 · 미결제 줄에 각각 찍힌다
public record BankWithdrawRequest(String bankTranId, long amount, String customerPrintContent,
		String unsettledPrintContent) {
}
