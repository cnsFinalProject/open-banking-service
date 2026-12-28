package com.br.openbanking.dto;

import java.time.Instant;
import java.util.List;

// 모의 은행 GET /accounts/{no}/transactions 응답. 새 거래부터 25건씩이고, amount는 들어온 돈이 양수 · 나간 돈이 음수다
// nextCursor는 다음 쪽이 없으면 null
public record BankTransactionListResponse(List<Item> items, Long nextCursor) {

	public record Item(String bankTranId, long amount, long balanceAfter, String printContent, Instant createdAt) {
	}

}
