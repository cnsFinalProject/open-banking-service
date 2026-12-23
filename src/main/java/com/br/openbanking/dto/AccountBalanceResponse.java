package com.br.openbanking.dto;

import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 잔액조회 응답(금결원 명세 v2.2.1 2.3.1). 값은 모두 문자열이고, 줄 값이 없는 칸은 빈 문자열이다
@JsonNaming(SnakeCaseStrategy.class)
public record AccountBalanceResponse(String apiTranId, String apiTranDtm, String rspCode, String rspMessage,
		String bankTranId, String bankTranDate, String bankCodeTran, String bankRspCode, String bankRspMessage,
		String fintechUseNum, String balanceAmt, String availableAmt, String accountType, String productName) {
}
