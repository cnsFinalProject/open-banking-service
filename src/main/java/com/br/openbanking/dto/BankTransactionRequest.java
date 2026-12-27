package com.br.openbanking.dto;

// 모의 은행 거래(출금 · 입금) 요청. 적요는 고객 줄 · 미결제 줄에 각각 찍힌다
public record BankTransactionRequest(String bankTranId, long amount, String customerPrintContent,
		String unsettledPrintContent) {
}
