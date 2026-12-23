package com.br.openbanking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 사용자정보조회 응답(금결원 명세 v2.2.1 2.2.1). 거절이면 rsp_message까지만 나간다
@JsonNaming(SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserInfoResponse(String apiTranId, String apiTranDtm, String rspCode, String rspMessage,
		String userSeqNo, String userName, String resCnt, List<Account> resList) {

	// 계좌번호는 가린 값만 싣는다
	@JsonNaming(SnakeCaseStrategy.class)
	public record Account(String fintechUseNum, String bankCodeStd, String bankName, String accountNumMasked,
			String accountHolderName, String accountType, String inquiryAgreeYn, String transferAgreeYn) {
	}

}
