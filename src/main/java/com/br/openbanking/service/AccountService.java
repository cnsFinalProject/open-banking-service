package com.br.openbanking.service;

import com.br.openbanking.client.BankClient;
import com.br.openbanking.dto.AccountBalanceResponse;
import com.br.openbanking.dto.BankBalanceResponse;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

// 등록 계좌 잔액조회. 거래 기록(tb_opbk_dlng_t)에는 남기지 않는다
// 은행 호출이 DB 트랜잭션 안에 들어가지 않게 @Transactional을 걸지 않는다
// 계좌번호 · 예금주 · 핀테크이용번호는 로그 · 예외에 남기지 않는다
@Slf4j
@Service
public class AccountService {

	// TODO(결정필요): 등록 계좌를 찾지 못했을 때의 rsp_code(user/me와 같은 가안)
	private static final String RSP_ACCOUNT_NOT_FOUND = "A0999";
	private static final String RSP_BANK_ERROR = "A0002";

	private final FintechAccountRepository accounts;
	private final BankRepository banks;
	private final BankClient bankClient;
	private final String encKey;
	private final String hashKey;

	public AccountService(FintechAccountRepository accounts, BankRepository banks, BankClient bankClient,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey) {
		this.accounts = accounts;
		this.banks = banks;
		this.bankClient = bankClient;
		this.encKey = encKey;
		this.hashKey = hashKey;
	}

	public AccountBalanceResponse getBalance(String bankTranId, String fintechUseNum) {
		FintechAccount account = accounts.findByFintechUseNum(fintechUseNum)
				.filter(found -> found.getStatus() == FintechAccountStatus.ACTIVE)
				.orElse(null);
		if (account == null) {
			return rejected(bankTranId, fintechUseNum, RSP_ACCOUNT_NOT_FOUND, "등록 계좌를 찾을 수 없습니다.", "", "", "");
		}
		// 은행은 외래 키라 반드시 있다
		Bank bank = banks.findById(account.getBankCodeStd()).orElseThrow();
		if (bank.getStatus() == BankStatus.MAINTENANCE) {
			// TODO(결정필요): 잔액조회의 점검 bank_rsp_code. 이체는 113 · 143으로 정했지만 잔액조회 코드는 아직 없다
			return rejected(bankTranId, fintechUseNum, RSP_BANK_ERROR, "참가은행 오류입니다.",
					bank.getBankCodeStd(), "", "은행 점검 중");
		}
		// 시드가 이미 있으면 키 없이도 서버가 뜨므로 생성자가 아니라 쓸 때 만든다
		String accountNum = new AccountNumberCipher(encKey, hashKey).decrypt(account.getAccountNumEncrypted());
		BankBalanceResponse balance = bankClient.getBalance(bank, accountNum).orElse(null);
		if (balance == null) {
			// TODO(결정필요): 은행에 계좌가 없을 때의 코드(가안). 시드가 서로 맞지 않을 때 난다
			return rejected(bankTranId, fintechUseNum, RSP_BANK_ERROR, "참가은행 오류입니다.",
					bank.getBankCodeStd(), "404", "계좌를 찾을 수 없습니다.");
		}
		// 은행이 주지 않는 칸이라 모의 고정값이다: account_type 1 = 수시입출금, product_name은 trade INT-TR-01과 같은 규칙
		return response(bankTranId, fintechUseNum, UserService.RSP_OK, "", bank.getBankCodeStd(), "000", "",
				String.valueOf(balance.balance()), String.valueOf(balance.availableBalance()),
				"1", bank.getBankName() + " 입출금");
	}

	private static AccountBalanceResponse rejected(String bankTranId, String fintechUseNum, String rspCode,
			String rspMessage, String bankCode, String bankRspCode, String bankRspMessage) {
		return response(bankTranId, fintechUseNum, rspCode, rspMessage, bankCode, bankRspCode, bankRspMessage,
				"", "", "", "");
	}

	private static AccountBalanceResponse response(String bankTranId, String fintechUseNum, String rspCode,
			String rspMessage, String bankCode, String bankRspCode, String bankRspMessage,
			String balanceAmt, String availableAmt, String accountType, String productName) {
		log.info("잔액조회 bank_tran_id={} bank={} rsp_code={} bank_rsp_code={}", bankTranId, bankCode, rspCode, bankRspCode);
		ZonedDateTime now = ZonedDateTime.now(UserService.KST);
		return new AccountBalanceResponse(UUID.randomUUID().toString(), now.format(UserService.TRAN_DTM), rspCode, rspMessage,
				bankTranId, now.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE), bankCode, bankRspCode, bankRspMessage,
				fintechUseNum, balanceAmt, availableAmt, accountType, productName);
	}

}
