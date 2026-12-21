package com.br.openbanking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

// 이체 접수 대장. 요청 한 번 = 한 줄. 같은 거래번호가 다시 오면 새로 접수하지 않는다(A0326, P3)
@Getter
@Entity
@Table(name = "tb_opbk_dlng_t")
public class OpenBankingTransaction {

	@Id
	@Column(name = "bank_dlng_id", columnDefinition = "char(20)")
	private String bankTranId;

	@Enumerated(EnumType.STRING)
	@Column(name = "dlng_type_cd", nullable = false, length = 20)
	private OpenBankingTransactionType type;

	// 등록 계좌는 (사용자, 핀테크이용번호) 두 값으로만 참조한다. 번호만 닫은 줄(CLOSED)은 둘 다 null
	@Column(name = "opbk_user_no", length = 10)
	private String userSeqNo;

	@Column(name = "fntc_utztn_no", columnDefinition = "char(24)")
	private String fintechUseNum;

	@Column(name = "amt", nullable = false)
	private long tranAmt;

	@Enumerated(EnumType.STRING)
	@Column(name = "stts_cd", nullable = false, length = 20)
	private OpenBankingTransactionStatus status;

	// 오픈뱅킹 응답 코드(예: A0000)
	@Column(name = "rspns_cd", length = 10)
	private String rspCode;

	// 000 성공 · 거절 코드 · 813 번호 닫음. 접수(RECEIVED)면 null
	@Column(name = "bank_rspns_cd", columnDefinition = "char(3)")
	private String bankRspCode;

	// 접수 시각
	@Column(name = "crt_dt", insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "mdfcn_dt", insertable = false, updatable = false)
	private Instant updatedAt;

	protected OpenBankingTransaction() {
	}

}
