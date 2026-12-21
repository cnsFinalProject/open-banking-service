package com.br.openbanking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

// 연결된 모의 은행과 점검 여부. 은행 목록(코드 · 이름)의 정본이다
@Getter
@Entity
@Table(name = "tb_bank_stts_m")
public class Bank {

	@Id
	@Column(name = "bank_cd", columnDefinition = "char(3)")
	private String bankCodeStd;

	@Column(name = "bank_nm", nullable = false, length = 50)
	private String bankName;

	// 이 은행 서버 주소. 은행 코드로 어느 은행을 부를지 고른다
	@Column(name = "srvr_addr", nullable = false)
	private String serverUrl;

	@Enumerated(EnumType.STRING)
	@Column(name = "stts_cd", nullable = false, length = 20)
	private BankStatus status;

	// MAINTENANCE면 반드시 있다(ck_bank_stts_chck)
	@Column(name = "chck_bgng_dt")
	private Instant maintenanceStartAt;

	// 끝 예정 시각. 모르면 null
	@Column(name = "chck_end_dt")
	private Instant maintenanceEndAt;

	@Column(name = "crt_dt", insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "mdfcn_dt", insertable = false, updatable = false)
	private Instant updatedAt;

	protected Bank() {
	}

}
