package com.br.openbanking.dto;

// 모의 은행 거래 응답. 업무 결과는 거절까지 HTTP 200이고 bankRspCode로 나눈다
public record BankTransactionResponse(String bankTranId, String bankRspCode) {
}
