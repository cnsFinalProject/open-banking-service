package com.br.openbanking.service;

import com.br.openbanking.config.SeedProperties;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingUserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 앱이 시작할 때 시드(팀원 8명 기준)를 넣는다. local · dev 프로필에만 있고, 그 밖의 프로필에서는 이 빈이 없다
// 은행 상태 · 사용자 · 등록 계좌 표가 모두 비어 있을 때만 한 트랜잭션으로 넣는다. 이미 있으면 건너뛰어 각자 시험한 데이터가 남는다
// 일부 표만 데이터가 있으면 넣지도 멈추지도 않고 경고만 남긴다
// 넣을 것: 은행 상태 2줄(901 · 902 OPEN) · 사용자 8명 · 사람마다 주계좌 1개 등록(홀수 번호 은행 A, 짝수 번호 은행 B)
// 다른 은행 계좌(미등록)는 은행 시드에만 있다. 엔티티에 값을 넣는 생성자가 없어 SQL로 넣는다
// 이름 · 키 값 · 계좌번호 원문은 로그 · 예외에 남기지 않는다. 설정이 비면 빠진 환경 변수 이름만 알리고 시작을 멈춘다
@Slf4j
@Service
@Profile({"local", "dev"})
@EnableConfigurationProperties(SeedProperties.class)
public class SeedService implements ApplicationRunner {

	static final int PEOPLE = 8;
	static final String BANK_A = "901";
	static final String BANK_B = "902";

	private final JdbcTemplate jdbc;
	private final BankRepository banks;
	private final OpenBankingUserRepository users;
	private final FintechAccountRepository accounts;
	private final SeedProperties seed;
	private final String encKey;
	private final String hashKey;

	public SeedService(JdbcTemplate jdbc, BankRepository banks, OpenBankingUserRepository users,
			FintechAccountRepository accounts, SeedProperties seed,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey) {
		this.jdbc = jdbc;
		this.banks = banks;
		this.users = users;
		this.accounts = accounts;
		this.seed = seed;
		this.encKey = encKey;
		this.hashKey = hashKey;
	}

	// 여기서 예외가 나면 Spring이 시작을 멈춘다
	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		long bankCount = banks.count();
		long userCount = users.count();
		long accountCount = accounts.count();
		if (bankCount > 0 && userCount > 0 && accountCount > 0) {
			log.info("시드가 이미 있어 건너뛴다");
			return;
		}
		if (bankCount > 0 || userCount > 0 || accountCount > 0) {
			log.warn("일부 표만 데이터가 있어 시드를 넣지 않았다. 볼륨을 지우거나 초기화가 필요하다:"
					+ " tb_bank_stts_m {}건 · tb_opbk_user_m {}건 · tb_fntc_bacnt_m {}건", bankCount, userCount, accountCount);
			return;
		}
		AccountNumberCipher cipher = cipher();
		rejectDuplicateNames();

		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr, stts_cd) values (?, ?, ?, 'OPEN')",
				BANK_A, "모의은행 A", seed.bankAUrl());
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr, stts_cd) values (?, ?, ?, 'OPEN')",
				BANK_B, "모의은행 B", seed.bankBUrl());

		for (int n = 1; n <= PEOPLE; n++) {
			// 환경 변수 앞뒤에 줄바꿈 · 공백이 섞여도 본인인증 이름과 글자 그대로 맞게 한다
			String name = seed.names().get(n - 1).strip();
			String userSeqNo = userSeqNo(n);
			String account = mainAccountNum(n);
			jdbc.update("insert into tb_opbk_user_m (opbk_user_no, sncn_cd, cust_id, user_nm) values (?, ?, ?, ?)",
					userSeqNo, String.format(Locale.ROOT, "SEEDAUTH%02d", n), String.format(Locale.ROOT, "C%04d", n), name);
			jdbc.update("insert into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm, stts_cd)"
					+ " values (?, ?, ?, ?, ?, ?, 'ACTIVE')",
					fintechUseNum(n), userSeqNo, mainBank(n), cipher.encrypt(account), cipher.hash(account), name);
		}
		log.info("시드를 넣었다: 은행 2 · 사용자 {} · 등록 계좌 {}", PEOPLE, PEOPLE);
	}

	// 빠진 설정을 한 번에 모아 이름만 알린다
	private AccountNumberCipher cipher() {
		List<String> missing = new ArrayList<>();
		if (isBlank(encKey)) {
			missing.add("MOCK_OPENBANKING_ACCOUNT_ENC_KEY");
		}
		if (isBlank(hashKey)) {
			missing.add("MOCK_OPENBANKING_ACCOUNT_HASH_KEY");
		}
		if (isBlank(seed.bankAUrl())) {
			missing.add("MOCK_BANK_A_URL");
		}
		if (isBlank(seed.bankBUrl())) {
			missing.add("MOCK_BANK_B_URL");
		}
		List<String> names = seed.names() == null ? List.of() : seed.names();
		for (int n = 1; n <= PEOPLE; n++) {
			if (names.size() < n || isBlank(names.get(n - 1))) {
				missing.add(String.format(Locale.ROOT, "SEED_NAME_%02d", n));
			}
		}
		if (!missing.isEmpty()) {
			throw new IllegalStateException("시드를 넣으려면 설정이 필요하다. 비어 있는 환경 변수: " + String.join(", ", missing));
		}
		try {
			return new AccountNumberCipher(encKey, hashKey);
		} catch (IllegalArgumentException e) {
			// 메시지에는 어느 키인지만 있고 값은 없다
			throw new IllegalStateException("MOCK_OPENBANKING_ACCOUNT_ENC_KEY · MOCK_OPENBANKING_ACCOUNT_HASH_KEY 형식이 맞지 않다: " + e.getMessage());
		}
	}

	// 회원과 오픈뱅킹 사용자를 이름으로 잇는다(명세 v0.6.50). 이름이 겹치면 사용자 찾기가 거절되어 가입이 막힌다
	private void rejectDuplicateNames() {
		List<String> names = seed.names().stream().limit(PEOPLE).map(String::strip).toList();
		List<String> duplicates = new ArrayList<>();
		for (int n = 1; n <= PEOPLE; n++) {
			int first = names.indexOf(names.get(n - 1)) + 1;
			if (first < n) {
				duplicates.add(String.format(Locale.ROOT, "SEED_NAME_%02d · SEED_NAME_%02d", first, n));
			}
		}
		if (!duplicates.isEmpty()) {
			throw new IllegalStateException("시드 이름이 서로 달라야 한다. 겹치는 환경 변수: " + String.join(", ", duplicates));
		}
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	// 사람 번호 n(1~8)으로 4-2 시드 표의 값을 만든다
	static String userSeqNo(int n) {
		return String.format(Locale.ROOT, "11000000%02d", n);
	}

	static String mainBank(int n) {
		return n % 2 == 1 ? BANK_A : BANK_B;
	}

	// 계좌번호: 앞 3자리 = 은행, 끝 6자리 = 사람 번호
	static String mainAccountNum(int n) {
		return String.format(Locale.ROOT, "%s-100-%06d", mainBank(n), n);
	}

	// 핀테크이용번호 24자 = 120 + 2026 + 17자리 일련번호(계좌번호를 담지 않는다)
	static String fintechUseNum(int n) {
		return String.format(Locale.ROOT, "1202026%017d", n);
	}

}
