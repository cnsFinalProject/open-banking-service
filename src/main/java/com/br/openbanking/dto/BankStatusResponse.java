package com.br.openbanking.dto;

import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// INT-OB-05 참가은행 상태조회 응답(금결원 명세 v2.2.1 2.6.1). 값은 모두 문자열이다
// 점검 시각과 은행 서버 주소는 내부용이라 싣지 않는다
@JsonNaming(SnakeCaseStrategy.class)
public record BankStatusResponse(String apiTranId, String apiTranDtm, String rspCode, String rspMessage,
		String resCnt, List<Bank> resList) {

	// bank_status는 Y 거래 가능 · E 종료(점검)
	@JsonNaming(SnakeCaseStrategy.class)
	public record Bank(String bankCodeStd, String bankName, String bankStatus) {
	}

}
