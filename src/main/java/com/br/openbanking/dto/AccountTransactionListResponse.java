package com.br.openbanking.dto;

import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// INT-OB-08 거래내역조회 응답. 값은 모두 문자열이고 없으면 빈 문자열이다
// 칸 이름은 금결원 명세 v2.2.1 2.3.2 그대로. balance_amt · tran_type · branch_name은 주지 않는다
@JsonNaming(SnakeCaseStrategy.class)
public record AccountTransactionListResponse(String apiTranId, String apiTranDtm, String rspCode, String rspMessage,
		String bankTranId, String bankTranDate, String bankCodeTran, String bankRspCode, String bankRspMessage,
		String fintechUseNum, String pageRecordCnt, String nextPageYn, String beforInquiryTraceInfo,
		List<Transaction> resList) {

	// bank_tran_id는 금결원에 없는 확장 칸. 이용기관이 자기가 보낸 이체를 알아보는 데 쓴다
	@JsonNaming(SnakeCaseStrategy.class)
	public record Transaction(String tranDate, String tranTime, String inoutType, String printContent, String tranAmt,
			String afterBalanceAmt, String bankTranId) {
	}

}
