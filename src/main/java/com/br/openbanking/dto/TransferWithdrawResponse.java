package com.br.openbanking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 출금이체 응답(INT-OB-01). 값은 모두 문자열이고 줄 값이 없으면 빈 문자열이다. bank_code_tran은 은행 점검일 때만 있다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferWithdrawResponse(String apiTranDtm, String rspCode, String rspMessage, String bankTranId,
		String bankTranDate, @JsonInclude(JsonInclude.Include.NON_NULL) String bankCodeTran, String bankRspCode,
		String bankRspMessage, String tranAmt, String wdLimitRemainAmt) {
}
