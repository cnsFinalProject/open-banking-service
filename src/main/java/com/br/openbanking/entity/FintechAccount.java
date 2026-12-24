package com.br.openbanking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

// 사용자가 등록한 은행 계좌와 핀테크이용번호. 바로바로는 계좌번호 대신 핀테크이용번호만 안다
@Getter
@Entity
@Table(name = "tb_fntc_bacnt_m")
public class FintechAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "sn")
	private Long id;

	@Column(name = "fntc_utztn_no", nullable = false, columnDefinition = "char(24)")
	private String fintechUseNum;

	// 사용자는 번호로만 참조한다
	@Column(name = "opbk_user_no", nullable = false, length = 10)
	private String userSeqNo;

	@Column(name = "bank_cd", nullable = false, columnDefinition = "char(3)")
	private String bankCodeStd;

	// 계좌번호 암호문(AES-256-GCM). AccountNumberCipher가 만들고 푼다
	@Column(name = "bacnt_no_enc", nullable = false, length = 255)
	private byte[] accountNumEncrypted;

	// 같은 사람이 같은 계좌를 두 번 등록하지 못하게 하는 열쇠(uk_fntc_bacnt_user_bank_bacnt). 계좌번호의 HMAC-SHA256 지문이고 AccountNumberCipher가 만든다
	@Column(name = "bacnt_no_hash", nullable = false, columnDefinition = "char(64)")
	private String accountNumHash;

	@Column(name = "dpstr_nm", nullable = false, length = 50)
	private String accountHolderName;

	@Enumerated(EnumType.STRING)
	@Column(name = "stts_cd", nullable = false, length = 20)
	private FintechAccountStatus status;

	@Column(name = "crt_dt", insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "mdfcn_dt", insertable = false, updatable = false)
	private Instant updatedAt;

	protected FintechAccount() {
	}

	// 해지된 계좌를 다시 연결한다. 핀테크이용번호는 그대로다
	public void reactivate() {
		this.status = FintechAccountStatus.ACTIVE;
	}

}
