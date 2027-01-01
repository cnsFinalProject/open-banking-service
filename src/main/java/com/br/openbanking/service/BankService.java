package com.br.openbanking.service;

import com.br.openbanking.dto.BankStatusResponse;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.repository.BankRepository;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 참가은행 상태조회. 은행 상태 표만 읽고 은행은 부르지 않는다
@Service
@RequiredArgsConstructor
public class BankService {

	private final BankRepository banks;

	// trade가 1분마다 불러서 정상 응답은 로그를 남기지 않는다
	@Transactional(readOnly = true)
	public BankStatusResponse getStatuses() {
		List<BankStatusResponse.Bank> list = banks.findAllByOrderByBankCodeStd().stream()
				.map(bank -> new BankStatusResponse.Bank(bank.getBankCodeStd(), bank.getBankName(),
						toKftcStatus(bank.getStatus())))
				.toList();
		return new BankStatusResponse(UUID.randomUUID().toString(),
				ZonedDateTime.now(UserService.KST).format(UserService.TRAN_DTM), UserService.RSP_OK, "",
				String.valueOf(list.size()), list);
	}

	// 끝 예정 시각은 보지 않는다. default를 두지 않아 상태 값이 늘면 컴파일이 막힌다
	private static String toKftcStatus(BankStatus status) {
		return switch (status) {
			case OPEN -> "Y";
			case MAINTENANCE -> "E";
		};
	}

}
