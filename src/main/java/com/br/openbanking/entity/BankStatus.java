package com.br.openbanking.entity;

// tb_bank_stts_m.stts_cd. 정상 / 점검 중(이 은행으로 새 이체를 보내지 않는다)
public enum BankStatus {
	OPEN,
	MAINTENANCE
}
