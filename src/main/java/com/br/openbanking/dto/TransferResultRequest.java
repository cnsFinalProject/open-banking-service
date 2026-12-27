package com.br.openbanking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy;
import tools.jackson.databind.annotation.JsonNaming;

// 이체결과조회 요청(INT-OB-03, 금결원 칸 이름). 한 번에 1건만 받는다
// check_type은 1 출금 · 2 입금과 반환. 번호 · 금액 · 요청 시각 규칙은 이체와 같다
@JsonNaming(SnakeCaseStrategy.class)
public record TransferResultRequest(
		@NotNull @Pattern(regexp = "[12]") String checkType,
		@NotNull @Pattern(regexp = "[0-9]{14}") String tranDtime,
		@NotNull @Pattern(regexp = "1") String reqCnt,
		@NotNull @Size(min = 1, max = 1) List<@NotNull @Valid Item> reqList) {

	@JsonNaming(SnakeCaseStrategy.class)
	public record Item(
			@NotBlank String tranNo,
			@NotNull @Pattern(regexp = "[A-Z0-9]{10}U[A-Z0-9]{9}") String orgBankTranId,
			@NotNull @Pattern(regexp = "[0-9]{8}") String orgBankTranDate,
			@NotNull @Pattern(regexp = "[1-9][0-9]{0,11}") String orgTranAmt) {

		// 2월 31일처럼 없는 날짜를 거른다. 빈 값은 @NotNull이 본다
		@AssertTrue
		public boolean isOrgBankTranDateReal() {
			if (orgBankTranDate == null) {
				return true;
			}
			try {
				LocalDate.parse(orgBankTranDate, DateTimeFormatter.BASIC_ISO_DATE);
				return true;
			} catch (DateTimeParseException e) {
				return false;
			}
		}

	}

	@AssertTrue
	public boolean isTranDtimeReal() {
		return tranDtime == null || TransferWithdrawRequest.isReal(tranDtime);
	}

}
