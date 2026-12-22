package com.br.openbanking.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.openbanking.TestcontainersConfiguration;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingUser;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingUserRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// dev 프로필로 띄우면 시작할 때 시드가 실제 DB(Testcontainers)에 들어가는지 본다. 이름 · 키는 가짜 값
// local 프로필은 Flyway 계정이 openbank_mig로 잡혀 있어 테스트 컨테이너와 맞지 않으므로 dev로 띄운다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=" + SeedServiceIntegrationTests.ENC_KEY,
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=" + SeedServiceIntegrationTests.HASH_KEY,
		"MOCK_BANK_A_URL=http://bank-a.test",
		"MOCK_BANK_B_URL=http://bank-b.test",
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=테스트팔"})
class SeedServiceIntegrationTests {

	// 테스트 전용 가짜 키(base64 32바이트)
	static final String ENC_KEY = "ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=";
	static final String HASH_KEY = "aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=";
	static final List<String> NAMES = List.of("테스트일", "테스트이", "테스트삼", "테스트사", "테스트오", "테스트육", "테스트칠", "테스트팔");

	final AccountNumberCipher cipher = new AccountNumberCipher(ENC_KEY, HASH_KEY);

	@Autowired
	SeedService seedService;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	BankRepository banks;

	@Autowired
	OpenBankingUserRepository users;

	@Autowired
	FintechAccountRepository accounts;

	@Test
	@DisplayName("은행 상태 2줄이 설정한 주소 · OPEN · 점검 시각 없음으로 들어간다")
	void 은행_상태_2줄() {
		Bank a = banks.findById("901").orElseThrow();
		Bank b = banks.findById("902").orElseThrow();

		assertThat(banks.count()).isEqualTo(2);
		assertThat(a.getBankName()).isEqualTo("모의은행 A");
		assertThat(a.getServerUrl()).isEqualTo("http://bank-a.test");
		assertThat(b.getBankName()).isEqualTo("모의은행 B");
		assertThat(b.getServerUrl()).isEqualTo("http://bank-b.test");
		for (Bank bank : List.of(a, b)) {
			assertThat(bank.getStatus()).isEqualTo(BankStatus.OPEN);
			assertThat(bank.getMaintenanceStartAt()).isNull();
			assertThat(bank.getMaintenanceEndAt()).isNull();
		}
	}

	@Test
	@DisplayName("사용자 8명이 시드 표의 번호 · 인가 코드 · 고객 ID와 설정한 이름으로 들어간다")
	void 사용자_8명() {
		assertThat(users.count()).isEqualTo(8);
		for (int n = 1; n <= 8; n++) {
			OpenBankingUser user = users.findById(String.format(Locale.ROOT, "11000000%02d", n)).orElseThrow();
			assertThat(user.getAuthCode()).isEqualTo(String.format(Locale.ROOT, "SEEDAUTH%02d", n));
			assertThat(user.getCustomerId()).isEqualTo(String.format(Locale.ROOT, "C%04d", n));
			assertThat(user.getUserName()).isEqualTo(NAMES.get(n - 1));
		}
	}

	@Test
	@DisplayName("사람마다 주계좌 1개가 등록되고 핀테크번호 · 은행 · 예금주 · 상태가 시드 표와 같다")
	void 사람마다_주계좌_1개() {
		assertThat(accounts.count()).isEqualTo(8);
		for (int n = 1; n <= 8; n++) {
			String userSeqNo = String.format(Locale.ROOT, "11000000%02d", n);
			Integer perUser = jdbc.queryForObject("select count(*) from tb_fntc_bacnt_m where opbk_user_no = ?", Integer.class, userSeqNo);
			FintechAccount account = accounts.findByFintechUseNum(String.format(Locale.ROOT, "1202026%017d", n)).orElseThrow();

			assertThat(perUser).isEqualTo(1);
			assertThat(account.getFintechUseNum()).hasSize(24);
			assertThat(account.getUserSeqNo()).isEqualTo(userSeqNo);
			assertThat(account.getBankCodeStd()).isEqualTo(n % 2 == 1 ? "901" : "902");
			assertThat(account.getAccountHolderName()).isEqualTo(NAMES.get(n - 1));
			assertThat(account.getStatus()).isEqualTo(FintechAccountStatus.ACTIVE);
		}
	}

	@Test
	@DisplayName("암호문을 풀면 계좌번호가 나오고, 지문은 같은 번호의 지문과 같고 계좌마다 다르다")
	void 암호문과_지문() {
		Set<String> hashes = new HashSet<>();
		for (int n = 1; n <= 8; n++) {
			String accountNum = String.format(Locale.ROOT, "%s-100-%06d", n % 2 == 1 ? "901" : "902", n);
			FintechAccount account = accounts.findByFintechUseNum(String.format(Locale.ROOT, "1202026%017d", n)).orElseThrow();

			assertThat(cipher.decrypt(account.getAccountNumEncrypted())).isEqualTo(accountNum);
			assertThat(account.getAccountNumHash()).isEqualTo(cipher.hash(accountNum));
			hashes.add(account.getAccountNumHash());
		}
		assertThat(hashes).hasSize(8);
	}

	@Test
	@DisplayName("다시 시작해도(시드를 한 번 더 돌려도) 이미 있으면 건너뛰어 줄 수가 그대로다")
	void 두_번_켜도_한_번만() {
		seedService.run(null);

		assertThat(banks.count()).isEqualTo(2);
		assertThat(users.count()).isEqualTo(8);
		assertThat(accounts.count()).isEqualTo(8);
	}

}
