package com.br.openbanking.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.openbanking.TestcontainersConfiguration;
import com.br.openbanking.dto.BankStatusResponse;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// 시드가 없는 프로필에서 가짜 은행 줄을 넣어 본다. 넣은 줄은 @Transactional로 되돌린다
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class BankServiceTests {

	@Autowired
	BankService bankService;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	EntityManager em;

	@BeforeEach
	void 은행_넣기() {
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr) values"
				+ " ('902', '테스트은행 B', 'http://bank-b.test'), ('901', '테스트은행 A', 'http://bank-a.test')");
	}

	void 점검(String bankCode) {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now(3) where bank_cd = ?", bankCode);
	}

	BankStatusResponse 조회() {
		// 테스트 트랜잭션 안에서는 앞서 읽은 엔티티가 남아 있어 비우고 DB에서 다시 읽는다
		em.clear();
		return bankService.getStatuses();
	}

	void 상태_확인(String a, String b) {
		assertThat(조회().resList()).containsExactly(
				new BankStatusResponse.Bank("901", "테스트은행 A", a),
				new BankStatusResponse.Bank("902", "테스트은행 B", b));
	}

	@Test
	@DisplayName("902만 점검이면 901은 Y, 902는 E이고 은행 코드 순서다")
	void 한_은행만_점검() {
		점검("902");

		상태_확인("Y", "E");
	}

	@Test
	@DisplayName("둘 다 점검이면 둘 다 E다")
	void 둘_다_점검() {
		점검("901");
		점검("902");

		상태_확인("E", "E");
	}

	@Test
	@DisplayName("점검에서 OPEN으로 되돌리면 바로 Y다")
	void 되돌리면_바로_Y() {
		점검("902");
		상태_확인("Y", "E");

		jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null where bank_cd = '902'");

		상태_확인("Y", "Y");
	}

	@Test
	@DisplayName("끝 예정 시각이 지났어도 상태가 점검이면 E다")
	void 끝_시각이_지나도_E() {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = '2026-01-01 00:00:00',"
				+ " chck_end_dt = '2026-01-01 01:00:00' where bank_cd = '902'");

		상태_확인("Y", "E");
	}

	@Test
	@DisplayName("은행 줄이 하나도 없으면 A0000, 개수 0, 빈 목록이다")
	void 은행이_없음() {
		jdbc.update("delete from tb_bank_stts_m");

		BankStatusResponse response = 조회();

		assertThat(response.rspCode()).isEqualTo("A0000");
		assertThat(response.resCnt()).isEqualTo("0");
		assertThat(response.resList()).isEmpty();
	}

}
