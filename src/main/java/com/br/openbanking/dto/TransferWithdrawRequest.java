package com.br.openbanking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 출금이체 요청(INT-OB-01, 금결원 칸 이름)
// bank_tran_id는 은행도 같은 형식으로 검사한다. 여기서 느슨하게 받으면 은행이 400을 주고 접수 대장에 RECEIVED 줄만 남는다
// tran_amt는 금결원 N(12)에 맞춰 12자리까지다. cntr_* · req_client_*는 필수 칸이라 있는지만 보고 쓰지 않는다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferWithdrawRequest(
		@NotNull @Pattern(regexp = "[A-Z0-9]{10}U[A-Z0-9]{9}") String bankTranId,
		@NotBlank String cntrAccountType,
		@NotBlank String cntrAccountNum,
		@NotBlank @Size(max = 20) String dpsPrintContent,
		@NotNull @Pattern(regexp = "[A-Za-z0-9]{24}") String fintechUseNum,
		@NotBlank @Size(max = 14) String wdPrintContent,
		@NotNull @Pattern(regexp = "[1-9][0-9]{0,11}") String tranAmt,
		@NotNull @Pattern(regexp = "[0-9]{14}") String tranDtime,
		@NotBlank String reqClientName,
		@NotBlank String reqClientNum,
		@NotNull @Pattern(regexp = "TR") String transferPurpose) {
}
