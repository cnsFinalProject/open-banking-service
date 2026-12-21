package com.br.openbanking.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.openbanking.TestcontainersConfiguration;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingTransaction;
import com.br.openbanking.entity.OpenBankingTransactionStatus;
import com.br.openbanking.entity.OpenBankingTransactionType;
import com.br.openbanking.entity.OpenBankingUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// 엔티티가 Flyway V1 · V3 표와 맞는지 본다. ddl-auto=validate라 칸 이름 · 타입이 어긋나면 컨텍스트가 뜨지 않는다
// 데이터는 테스트 안에서 SQL로 넣는다(가짜 값). 각 테스트가 끝나면 되돌린다
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@Transactional
class RepositoryMappingTests {

	static final String FINTECH_USE_NUM = "120202699999999999999901";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	BankRepository banks;

	@Autowired
	OpenBankingUserRepository users;

	@Autowired
	FintechAccountRepository accounts;

	@Autowired
	OpenBankingTransactionRepository transactions;

	void 은행_사용자_계좌_넣기() {
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr) values ('999', '테스트은행', 'http://localhost:1')");
		jdbc.update("insert into tb_opbk_user_m (opbk_user_no, sncn_cd, cust_id, user_nm) values ('TESTUSER01', 'TESTAUTH01', 'TESTCUST', '테스트')");
		jdbc.update("insert into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm) values (?, 'TESTUSER01', '999', ?, ?, '테스트')",
				FINTECH_USE_NUM, new byte[] {0, 1, 2, (byte) 0xFF}, "b".repeat(64));
	}

	@Test
	@DisplayName("은행 줄을 읽으면 코드 · 이름 · 주소 · 상태 · 시각이 엔티티에 담긴다")
	void 은행_매핑() {
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr) values ('999', '테스트은행', 'http://localhost:1')");

		Bank bank = banks.findById("999").orElseThrow();

		assertThat(bank.getBankName()).isEqualTo("테스트은행");
		assertThat(bank.getServerUrl()).isEqualTo("http://localhost:1");
		assertThat(bank.getStatus()).isEqualTo(BankStatus.OPEN);
		assertThat(bank.getMaintenanceStartAt()).isNull();
		assertThat(bank.getMaintenanceEndAt()).isNull();
		assertThat(bank.getCreatedAt()).isNotNull();
		assertThat(bank.getUpdatedAt()).isNotNull();
	}

	@Test
	@DisplayName("점검 중인 은행은 점검 시작 · 끝 시각과 함께 읽힌다")
	void 점검_은행_매핑() {
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr, stts_cd, chck_bgng_dt, chck_end_dt) values ('998', '테스트은행2', 'http://localhost:2', 'MAINTENANCE', '2026-01-01 00:00:00.000', '2026-01-01 01:00:00.000')");

		Bank bank = banks.findById("998").orElseThrow();

		assertThat(bank.getStatus()).isEqualTo(BankStatus.MAINTENANCE);
		assertThat(bank.getMaintenanceStartAt()).hasToString("2026-01-01T00:00:00Z");
		assertThat(bank.getMaintenanceEndAt()).hasToString("2026-01-01T01:00:00Z");
	}

	@Test
	@DisplayName("사용자 줄은 사용자번호로 찾고 인가 코드 · 고객 ID · 이름이 담긴다")
	void 사용자_매핑() {
		jdbc.update("insert into tb_opbk_user_m (opbk_user_no, sncn_cd, cust_id, user_nm) values ('TESTUSER01', 'TESTAUTH01', 'TESTCUST', '테스트')");

		OpenBankingUser user = users.findById("TESTUSER01").orElseThrow();

		assertThat(user.getAuthCode()).isEqualTo("TESTAUTH01");
		assertThat(user.getCustomerId()).isEqualTo("TESTCUST");
		assertThat(user.getUserName()).isEqualTo("테스트");
		assertThat(user.getCreatedAt()).isNotNull();
	}

	@Test
	@DisplayName("등록 계좌는 핀테크이용번호로 찾고 암호문 바이트가 그대로 읽힌다")
	void 등록_계좌_매핑() {
		은행_사용자_계좌_넣기();

		FintechAccount account = accounts.findByFintechUseNum(FINTECH_USE_NUM).orElseThrow();

		assertThat(account.getId()).isNotNull();
		assertThat(account.getUserSeqNo()).isEqualTo("TESTUSER01");
		assertThat(account.getBankCodeStd()).isEqualTo("999");
		assertThat(account.getAccountNumEncrypted()).containsExactly(0, 1, 2, (byte) 0xFF);
		assertThat(account.getAccountNumHash()).isEqualTo("b".repeat(64));
		assertThat(account.getAccountHolderName()).isEqualTo("테스트");
		assertThat(account.getStatus()).isEqualTo(FintechAccountStatus.ACTIVE);
		assertThat(account.getCreatedAt()).isNotNull();
	}

	@Test
	@DisplayName("접수 대장은 거래번호로 찾고 유형 · 사용자 · 핀테크이용번호 · 금액 · 상태 · 응답 코드가 담긴다")
	void 접수_대장_매핑() {
		은행_사용자_계좌_넣기();
		String id = "TESTBANKTRAN00000001";
		jdbc.update("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, opbk_user_no, fntc_utztn_no, amt, stts_cd, rspns_cd, bank_rspns_cd) values (?, 'WITHDRAW', 'TESTUSER01', ?, 1000, 'SUCCEEDED', 'A0000', '000')",
				id, FINTECH_USE_NUM);

		OpenBankingTransaction tx = transactions.findById(id).orElseThrow();

		assertThat(tx.getType()).isEqualTo(OpenBankingTransactionType.WITHDRAW);
		assertThat(tx.getUserSeqNo()).isEqualTo("TESTUSER01");
		assertThat(tx.getFintechUseNum()).isEqualTo(FINTECH_USE_NUM);
		assertThat(tx.getTranAmt()).isEqualTo(1000L);
		assertThat(tx.getStatus()).isEqualTo(OpenBankingTransactionStatus.SUCCEEDED);
		assertThat(tx.getRspCode()).isEqualTo("A0000");
		assertThat(tx.getBankRspCode()).isEqualTo("000");
		assertThat(tx.getCreatedAt()).isNotNull();
	}

	@Test
	@DisplayName("번호만 닫은 줄은 사용자 · 핀테크이용번호 없이 813으로 읽힌다")
	void 닫은_번호_매핑() {
		String id = "TESTBANKTRAN00000002";
		jdbc.update("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, amt, stts_cd, bank_rspns_cd) values (?, 'DEPOSIT', 1000, 'CLOSED', '813')", id);

		OpenBankingTransaction tx = transactions.findById(id).orElseThrow();

		assertThat(tx.getType()).isEqualTo(OpenBankingTransactionType.DEPOSIT);
		assertThat(tx.getUserSeqNo()).isNull();
		assertThat(tx.getFintechUseNum()).isNull();
		assertThat(tx.getStatus()).isEqualTo(OpenBankingTransactionStatus.CLOSED);
		assertThat(tx.getBankRspCode()).isEqualTo("813");
	}

}
