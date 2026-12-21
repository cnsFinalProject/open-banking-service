package com.br.openbanking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

// 오픈뱅킹 사용자. 출금 하루 한도를 이 사용자 단위로 센다
@Getter
@Entity
@Table(name = "tb_opbk_user_m")
public class OpenBankingUser {

	@Id
	@Column(name = "opbk_user_no", length = 10)
	private String userSeqNo;

	// 인가 코드. 모의에서만 이 값으로 사람을 가리킨다(uk_opbk_user_sncn_cd)
	@Column(name = "sncn_cd", nullable = false, length = 64)
	private String authCode;

	// 은행 계좌(tb_bacnt_m.cust_id)의 주인과 같은 값
	@Column(name = "cust_id", nullable = false, length = 64)
	private String customerId;

	@Column(name = "user_nm", nullable = false, length = 50)
	private String userName;

	@Column(name = "crt_dt", insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "mdfcn_dt", insertable = false, updatable = false)
	private Instant updatedAt;

	protected OpenBankingUser() {
	}

}
