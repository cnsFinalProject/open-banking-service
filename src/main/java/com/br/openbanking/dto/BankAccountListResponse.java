package com.br.openbanking.dto;

import java.util.List;

// 모의 은행 GET /clients/{id}/accounts 응답
public record BankAccountListResponse(List<Account> items) {

	// status: ACTIVE / SUSPENDED / CLOSED
	public record Account(String accountNo, String holderName, String status) {
	}

}
