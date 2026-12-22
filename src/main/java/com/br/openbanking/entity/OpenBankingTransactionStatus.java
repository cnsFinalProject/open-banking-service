package com.br.openbanking.entity;

// tb_opbk_dlng_t.stts_cd. 접수(은행 부르기 전 먼저 커밋) / 성공 / 거절 / 번호 닫음(813)
public enum OpenBankingTransactionStatus {
	RECEIVED,
	SUCCEEDED,
	REJECTED,
	CLOSED
}
