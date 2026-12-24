package com.br.openbanking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 모의 계좌 연결 응답(INT-OB-04). 계좌 칸 이름은 user/me의 res_list와 같다. 거절이면 계좌 칸이 없고, 은행이 거절했을 때만 bank_rsp_code가 있다
@JsonNaming(SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AccountLinkResponse(String rspCode, String rspMessage, String bankRspCode, String fintechUseNum,
		String bankCodeStd, String accountNumMasked, String accountHolderName) {

	public static AccountLinkResponse rejected(String rspCode, String rspMessage, String bankRspCode) {
		return new AccountLinkResponse(rspCode, rspMessage, bankRspCode, null, null, null, null);
	}

}
