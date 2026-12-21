package com.br.openbanking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountNumberCipherTests {

	// 테스트 전용 가짜 키(각 32바이트)
	static final String ENC_KEY = key('e');
	static final String HASH_KEY = key('h');
	static final String ACCOUNT = "999-100-000001";

	final AccountNumberCipher cipher = new AccountNumberCipher(ENC_KEY, HASH_KEY);

	static String key(char fill) {
		return Base64.getEncoder().encodeToString(String.valueOf(fill).repeat(32).getBytes());
	}

	@Test
	@DisplayName("암호문을 풀면 원래 계좌번호가 나온다")
	void 풀면_원래_번호() {
		assertThat(cipher.decrypt(cipher.encrypt(ACCOUNT))).isEqualTo(ACCOUNT);
	}

	@Test
	@DisplayName("같은 번호도 암호화할 때마다 암호문이 다르고, 암호문에 원문이 보이지 않는다")
	void 매번_다른_암호문() {
		byte[] first = cipher.encrypt(ACCOUNT);
		byte[] second = cipher.encrypt(ACCOUNT);

		assertThat(first).isNotEqualTo(second);
		assertThat(new String(first)).doesNotContain(ACCOUNT);
		// IV 12 + 번호 + 태그 16바이트. 표 칸(VARBINARY 255)에 들어간다
		assertThat(first).hasSize(12 + ACCOUNT.length() + 16);
	}

	@Test
	@DisplayName("같은 번호면 같은 지문, 다른 번호면 다른 지문이고 소문자 hex 64자다")
	void 같은_번호면_같은_지문() {
		String hash = cipher.hash(ACCOUNT);

		assertThat(hash).isEqualTo(new AccountNumberCipher(ENC_KEY, HASH_KEY).hash(ACCOUNT));
		assertThat(hash).isNotEqualTo(cipher.hash("999-100-000002"));
		assertThat(hash).matches("^[0-9a-f]{64}$");
	}

	@Test
	@DisplayName("해시 키가 다르면 같은 번호라도 지문이 다르다")
	void 해시_키가_다르면_다른_지문() {
		assertThat(new AccountNumberCipher(ENC_KEY, key('x')).hash(ACCOUNT)).isNotEqualTo(cipher.hash(ACCOUNT));
	}

	@Test
	@DisplayName("다른 암호화 키로는 풀지 못한다")
	void 키가_틀리면_실패() {
		byte[] encrypted = cipher.encrypt(ACCOUNT);
		AccountNumberCipher other = new AccountNumberCipher(key('x'), HASH_KEY);

		assertThatThrownBy(() -> other.decrypt(encrypted)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("암호문이 한 바이트라도 바뀌면 풀지 못한다")
	void 바뀐_암호문은_실패() {
		byte[] encrypted = cipher.encrypt(ACCOUNT);
		encrypted[encrypted.length - 1] ^= 1;

		assertThatThrownBy(() -> cipher.decrypt(encrypted)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("키가 base64가 아니거나 32바이트가 아니면 만들지 못하고, 메시지에 키 값이 없다")
	void 잘못된_키는_거절() {
		String notBase64 = "not-base64-key!";
		String shortKey = Base64.getEncoder().encodeToString("short".getBytes());

		assertThatThrownBy(() -> new AccountNumberCipher(notBase64, HASH_KEY))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageNotContaining(notBase64)
				.hasNoCause();
		assertThatThrownBy(() -> new AccountNumberCipher(ENC_KEY, shortKey))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageNotContaining(shortKey);
		assertThatThrownBy(() -> new AccountNumberCipher("", HASH_KEY)).isInstanceOf(IllegalArgumentException.class);
	}

}
