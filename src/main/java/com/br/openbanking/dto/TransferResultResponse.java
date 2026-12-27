package com.br.openbanking.dto;

import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 이체결과조회 응답(INT-OB-03). 값은 모두 문자열이다. api_tran_dtm은 조회한 시각이고, 거래 번호 · 날짜 · 금액은 요청의 원거래 값이다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferResultResponse(String apiTranDtm, String rspCode, String rspMessage, String resCnt,
		List<Item> resList) {

	@JsonNaming(SnakeCaseStrategy.class)
	public record Item(String tranNo, String bankTranId, String bankTranDate, String bankRspCode, String bankRspMessage,
			String tranAmt) {
	}

}
