package com.br.openbanking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 모의 사용자 찾기 응답(INT-OB-06). 거절이면 user_seq_no 칸이 없다
@JsonNaming(SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserLookupResponse(String rspCode, String rspMessage, String userSeqNo) {
}
