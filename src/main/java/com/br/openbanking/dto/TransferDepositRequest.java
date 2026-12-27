package com.br.openbanking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 입금이체 요청(INT-OB-02, 금결원 칸 이름). 한 번에 1건만 받는다
// 형식 규칙은 출금이체와 같다. cntr_* · tran_no · req_client_*는 필수 칸이라 있는지만 본다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferDepositRequest(
		@NotBlank String cntrAccountType,
		@NotBlank String cntrAccountNum,
		@NotBlank @Size(max = 20) String wdPrintContent,
		@NotNull @Pattern(regexp = "off") String nameCheckOption,
		@NotNull @Pattern(regexp = "[0-9]{14}") String tranDtime,
		@NotNull @Pattern(regexp = "1") String reqCnt,
		@NotNull @Size(min = 1, max = 1) List<@NotNull @Valid Item> reqList) {

	@JsonNaming(SnakeCaseStrategy.class)
	public record Item(
			@NotBlank String tranNo,
			@NotNull @Pattern(regexp = "[A-Z0-9]{10}U[A-Z0-9]{9}") String bankTranId,
			@NotNull @Pattern(regexp = "[A-Za-z0-9]{24}") String fintechUseNum,
			@NotBlank @Size(max = 20) String printContent,
			@NotNull @Pattern(regexp = "[1-9][0-9]{0,11}") String tranAmt,
			@NotBlank String reqClientName,
			@NotBlank String reqClientNum,
			@NotNull @Pattern(regexp = "TR") String transferPurpose) {
	}

	@AssertTrue
	public boolean isTranDtimeReal() {
		return tranDtime == null || TransferWithdrawRequest.isReal(tranDtime);
	}

}
