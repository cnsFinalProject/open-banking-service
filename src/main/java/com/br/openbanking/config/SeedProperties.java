package com.br.openbanking.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

// 시드 설정(local · dev). 이름은 실명이라 저장소에 넣지 않고 실행 환경에서만 준다
// names[0] ~ names[7] = SEED_NAME_01 ~ SEED_NAME_08
@ConfigurationProperties("openbanking.seed")
public record SeedProperties(String bankAUrl, String bankBUrl, List<String> names) {

	// record 기본 toString은 실명을 그대로 찍으므로 개수만 보인다
	@Override
	public String toString() {
		return "SeedProperties[bankAUrl=" + bankAUrl + ", bankBUrl=" + bankBUrl
				+ ", names=" + (names == null ? 0 : names.size()) + "개(값 숨김)]";
	}

}
