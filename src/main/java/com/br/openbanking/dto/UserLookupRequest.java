package com.br.openbanking.dto;

import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 검증 애너테이션을 달지 않는다: 검증 실패 로그에 실명이 남는다. 비었거나 너무 긴 이름은 0명이라 거절된다
@JsonNaming(SnakeCaseStrategy.class)
public record UserLookupRequest(String userName) {
}
