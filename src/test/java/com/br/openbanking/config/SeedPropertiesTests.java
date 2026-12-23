package com.br.openbanking.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SeedPropertiesTests {

	static final List<String> NAMES = List.of("테스트일", "테스트이", "테스트삼", "테스트사", "테스트오", "테스트육", "테스트칠", "테스트팔");

	@Test
	@DisplayName("설정 객체를 문자열로 찍어도 이름은 나오지 않고 개수만 보인다")
	void 문자열에_이름_없음() {
		SeedProperties properties = new SeedProperties("http://bank-a.test", "http://bank-b.test", NAMES);

		assertThat(properties.toString()).doesNotContain(NAMES).contains("names=8개(값 숨김)");
	}

}
