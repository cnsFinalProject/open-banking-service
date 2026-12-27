package com.br.openbanking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 입금이체 응답(INT-OB-02). 값은 모두 문자열이고 줄 값이 없으면 빈 문자열이다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferDepositResponse(String apiTranDtm, String rspCode, String rspMessage, String resCnt,
		List<Item> resList) {

	// TODO(결정필요): 은행 점검일 때만 있는 bank_code_tran의 위치가 명세에 분명하지 않아 res_list 안에 둔다(가안)
	@JsonNaming(SnakeCaseStrategy.class)
	public record Item(String tranNo, String bankTranId, String bankTranDate,
			@JsonInclude(JsonInclude.Include.NON_NULL) String bankCodeTran, String bankRspCode, String bankRspMessage,
			String tranAmt) {
	}

}
