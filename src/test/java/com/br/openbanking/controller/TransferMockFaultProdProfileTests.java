package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.openbanking.service.AccountNumberCipher;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.ActiveProfiles;

// 운영 프로필에는 장애 시연 빈이 없다. 시드도 없어 등록 계좌를 직접 넣는다
@ActiveProfiles(value = "prod", inheritProfiles = false)
class TransferMockFaultProdProfileTests extends TransferApiTestSupport {

	@BeforeEach
	void insertAccount(@Value("${openbanking.account.enc-key}") String encKey,
			@Value("${openbanking.account.hash-key}") String hashKey) {
		AccountNumberCipher cipher = new AccountNumberCipher(encKey, hashKey);
		jdbc.update("insert ignore into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr, stts_cd) values ('901', '모의은행 A', ?, 'OPEN')",
				"http://127.0.0.1:" + BANK.getAddress().getPort());
		jdbc.update("insert ignore into tb_opbk_user_m (opbk_user_no, sncn_cd, cust_id, user_nm)"
				+ " values ('1100000001', 'SEEDAUTH01', 'C0001', '테스트일')");
		jdbc.update("insert ignore into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm, stts_cd)"
				+ " values (?, '1100000001', '901', ?, ?, '테스트일', 'ACTIVE')", FINTECH_1, cipher.encrypt("901-100-000001"),
				cipher.hash("901-100-000001"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"REJECT", "NO_RESPONSE_BEFORE", "NO_RESPONSE_AFTER", "LATE", "모르는값"})
	@DisplayName("운영 프로필에서는 헤더를 무시하고 은행을 불러 정상으로 답한다")
	void 운영_프로필은_헤더_무시(String fault) throws Exception {
		expect(mvc.perform(TransferMockFaultApiTests.transfer(TransferMockFaultApiTests.WITHDRAW, FINTECH_1, 300_000)
				.header("X-API-Key", KEY).header("X-Mock-Fault", fault)), "A0000", "000", "9700000");
		TransferMockFaultApiTests.expectCode(TransferMockFaultApiTests.DEPOSIT,
				mvc.perform(TransferMockFaultApiTests.request(TransferDepositApiTests.URL,
						TransferDepositApiTests.depositBody(List.of(TransferDepositApiTests.item(2, FINTECH_1, 300_000))))
						.header("X-API-Key", KEY).header("X-Mock-Fault", fault)), "A0000", "000");

		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
		assertThat(CALLS).hasSize(2);
	}

}
