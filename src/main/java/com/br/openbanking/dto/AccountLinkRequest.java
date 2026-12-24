package com.br.openbanking.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 모의 계좌 연결 요청(INT-OB-04)
@JsonNaming(SnakeCaseStrategy.class)
public record AccountLinkRequest(
		@NotNull @Pattern(regexp = "[A-Za-z0-9]{10}") String userSeqNo,
		@NotNull @Pattern(regexp = "[A-Za-z0-9]{3}") String bankCodeStd) {
}
