package com.br.openbanking.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

// 시드 설정(local · dev). 이름은 실명이라 저장소에 넣지 않고 실행 환경에서만 준다
// names[0] ~ names[7] = SEED_NAME_01 ~ SEED_NAME_08
@ConfigurationProperties("openbanking.seed")
public record SeedProperties(String bankAUrl, String bankBUrl, List<String> names) {
}
