package com.br.openbanking.dto;

// 모의 은행 GET /accounts/{no}/balance 응답 중 쓰는 칸. 금액은 원 단위
public record BankBalanceResponse(long balance, long availableBalance) {
}
