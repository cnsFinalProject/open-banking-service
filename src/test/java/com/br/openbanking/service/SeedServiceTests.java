package com.br.openbanking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.br.openbanking.config.SeedProperties;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingUserRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

// 시드 설정 검사와 프로필별 빈 등록을 DB 없이 본다
// 시드는 ApplicationRunner라 여기서 예외가 나면 Spring이 시작을 멈춘다
@ExtendWith(OutputCaptureExtension.class)
class SeedServiceTests {

	static final String ENC_KEY = SeedServiceIntegrationTests.ENC_KEY;
	static final String HASH_KEY = SeedServiceIntegrationTests.HASH_KEY;
	static final String A_URL = "http://bank-a.test";
	static final String B_URL = "http://bank-b.test";

	final JdbcTemplate jdbc = mock(JdbcTemplate.class);
	final BankRepository banks = mock(BankRepository.class);
	final OpenBankingUserRepository users = mock(OpenBankingUserRepository.class);
	final FintechAccountRepository accounts = mock(FintechAccountRepository.class);

	SeedService service(String encKey, String hashKey, String aUrl, String bUrl, List<String> names) {
		return new SeedService(jdbc, banks, users, accounts, new SeedProperties(aUrl, bUrl, names), encKey, hashKey);
	}

	@Test
	@DisplayName("표가 비어 있는데 키 · 은행 주소 · 이름이 비면 빠진 환경 변수 이름만 알리고 멈추며 아무것도 넣지 않는다")
	void 값이_비면_시작_실패() {
		when(banks.count()).thenReturn(0L);
		List<String> names = Arrays.asList("테스트일", "테스트이", "", "테스트사", "테스트오", "테스트육", "테스트칠", null);
		SeedService service = service("", HASH_KEY, A_URL, " ", names);

		assertThatThrownBy(() -> service.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("MOCK_OPENBANKING_ACCOUNT_ENC_KEY")
				.hasMessageContaining("MOCK_BANK_B_URL")
				.hasMessageContaining("SEED_NAME_03")
				.hasMessageContaining("SEED_NAME_08")
				.hasMessageNotContaining("MOCK_OPENBANKING_ACCOUNT_HASH_KEY")
				.hasMessageNotContaining("MOCK_BANK_A_URL")
				.hasMessageNotContaining("SEED_NAME_01")
				// 설정 값(키 · 주소 · 이름)은 메시지에 없다
				.hasMessageNotContaining(HASH_KEY)
				.hasMessageNotContaining(A_URL)
				.hasMessageNotContaining("테스트일");
		verifyNoInteractions(jdbc);
	}

	@Test
	@DisplayName("이름 목록이 8개보다 적으면 모자란 번호를 빠진 이름으로 알린다")
	void 이름이_모자라면_실패() {
		when(banks.count()).thenReturn(0L);
		SeedService service = service(ENC_KEY, HASH_KEY, A_URL, B_URL, List.of("테스트일"));

		assertThatThrownBy(() -> service.run(null))
				.hasMessageContaining("SEED_NAME_02")
				.hasMessageContaining("SEED_NAME_08")
				.hasMessageNotContaining("SEED_NAME_01");
		verifyNoInteractions(jdbc);
	}

	@Test
	@DisplayName("키가 base64 32바이트가 아니면 키 이름만 알리고 멈추며, 키 값은 메시지에 없다")
	void 키_형식이_틀리면_실패() {
		when(banks.count()).thenReturn(0L);
		String badKey = "not-base64-key!";
		SeedService service = service(badKey, HASH_KEY, A_URL, B_URL, SeedServiceIntegrationTests.NAMES);

		assertThatThrownBy(() -> service.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("MOCK_OPENBANKING_ACCOUNT_ENC_KEY")
				.hasMessageNotContaining(badKey)
				.hasNoCause();
		verifyNoInteractions(jdbc);
	}

	@Test
	@DisplayName("이름 앞뒤에 공백 · 줄바꿈이 섞여도 떼고 사용자 이름 · 예금주로 저장한다")
	void 이름_앞뒤_공백은_떼고_저장() {
		List<String> names = SeedServiceIntegrationTests.NAMES.stream().map(name -> " " + name + " \n").toList();
		SeedService service = service(ENC_KEY, HASH_KEY, A_URL, B_URL, names);

		service.run(null);

		for (int n = 1; n <= 8; n++) {
			String name = SeedServiceIntegrationTests.NAMES.get(n - 1);
			verify(jdbc).update(contains("tb_opbk_user_m"), eq(SeedService.userSeqNo(n)), any(), any(), eq(name));
			verify(jdbc).update(contains("tb_fntc_bacnt_m"), eq(SeedService.fintechUseNum(n)), any(), any(), any(), any(), eq(name));
		}
	}

	@Test
	@DisplayName("공백을 떼면 같은 이름이 있으면 겹치는 번호만 알리고 멈추며, 이름 값은 메시지에 없고 아무것도 넣지 않는다")
	void 이름이_겹치면_실패() {
		List<String> names = List.of("테스트일", "테스트이", "테스트삼", "테스트사", " 테스트삼 \n", "테스트육", "테스트칠", "테스트팔");
		SeedService service = service(ENC_KEY, HASH_KEY, A_URL, B_URL, names);

		assertThatThrownBy(() -> service.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageEndingWith("겹치는 환경 변수: SEED_NAME_03 · SEED_NAME_05")
				.hasMessageNotContaining("테스트");
		verifyNoInteractions(jdbc);
	}

	@Test
	@DisplayName("이미 시드가 있으면 설정이 비어 있어도 멈추지 않고 건너뛴다")
	void 이미_있으면_건너뜀() {
		when(banks.count()).thenReturn(2L);
		when(users.count()).thenReturn(8L);
		when(accounts.count()).thenReturn(8L);
		SeedService service = service("", "", "", "", List.of());

		service.run(null);

		verifyNoInteractions(jdbc);
	}

	@Test
	@DisplayName("사용자 표에만 데이터가 있으면 아무것도 넣지 않고 멈추지도 않으며, 표 이름과 건수를 경고로 남긴다")
	void 일부만_있으면_경고만(CapturedOutput output) {
		when(users.count()).thenReturn(3L);
		SeedService service = service(ENC_KEY, HASH_KEY, A_URL, B_URL, SeedServiceIntegrationTests.NAMES);

		service.run(null);

		verifyNoInteractions(jdbc);
		assertThat(output).contains("WARN", "일부 표만 데이터가 있어 시드를 넣지 않았다",
				"tb_bank_stts_m 0건", "tb_opbk_user_m 3건", "tb_fntc_bacnt_m 0건");
	}

	@Test
	@DisplayName("기본 언어가 아랍어(ar-EG)여도 번호가 아라비아 숫자(0~9)로 나온다")
	void 기본_언어가_달라도_번호는_같다() {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("ar-EG"));

			assertThat(SeedService.userSeqNo(1)).isEqualTo("1100000001");
			assertThat(SeedService.mainAccountNum(1)).isEqualTo("901-100-000001");
			assertThat(SeedService.fintechUseNum(1)).isEqualTo("120202600000000000000001");
		} finally {
			Locale.setDefault(original);
		}
	}

	// @Profile만 보므로 DB 대신 가짜 빈을 넣고 컨텍스트를 띄운다
	final ApplicationContextRunner contexts = new ApplicationContextRunner()
			.withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
			.withBean(BankRepository.class, () -> mock(BankRepository.class))
			.withBean(OpenBankingUserRepository.class, () -> mock(OpenBankingUserRepository.class))
			.withBean(FintechAccountRepository.class, () -> mock(FintechAccountRepository.class))
			.withUserConfiguration(SeedService.class);

	@Test
	@DisplayName("local 프로필로 켜면 시드 빈이 생긴다")
	void local이면_시드_빈() {
		contexts.withPropertyValues("spring.profiles.active=local")
				.run(context -> assertThat(context).hasSingleBean(SeedService.class));
	}

	@Test
	@DisplayName("dev 프로필로 켜면 시드 빈이 생긴다")
	void dev이면_시드_빈() {
		contexts.withPropertyValues("spring.profiles.active=dev")
				.run(context -> assertThat(context).hasSingleBean(SeedService.class));
	}

	@Test
	@DisplayName("프로필이 없거나 local · dev가 아니면(prod 등) 시드 빈이 없다")
	void 다른_프로필이면_시드_빈_없음() {
		contexts.run(context -> assertThat(context).doesNotHaveBean(SeedService.class));
		contexts.withPropertyValues("spring.profiles.active=prod")
				.run(context -> assertThat(context).doesNotHaveBean(SeedService.class));
	}

}
