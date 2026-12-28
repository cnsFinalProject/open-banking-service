package com.br.openbanking.service;

import com.br.openbanking.client.BankClient;
import com.br.openbanking.dto.AccountBalanceResponse;
import com.br.openbanking.dto.AccountLinkResponse;
import com.br.openbanking.dto.AccountTransactionListResponse;
import com.br.openbanking.dto.BankAccountListResponse;
import com.br.openbanking.dto.BankBalanceResponse;
import com.br.openbanking.dto.BankTransactionListResponse;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingUser;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingUserRepository;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 등록 계좌 잔액조회 · 거래내역조회 · 모의 계좌 연결. 거래 기록(tb_opbk_dlng_t)에는 남기지 않는다
// 은행 호출이 DB 트랜잭션 안에 들어가지 않게 @Transactional을 걸지 않는다. 계좌 저장만 TransactionTemplate으로 짧게 묶는다
// 계좌번호 · 예금주 · 핀테크이용번호 · 사용자 번호 · 고객 ID는 로그 · 예외에 남기지 않는다
@Slf4j
@Service
public class AccountService {

	// TODO(결정필요): 등록 계좌를 찾지 못했을 때의 rsp_code(user/me와 같은 가안)
	private static final String RSP_ACCOUNT_NOT_FOUND = "A0999";
	private static final String RSP_BANK_ERROR = "A0002";

	private static final SecureRandom RANDOM = new SecureRandom();

	private final OpenBankingUserRepository users;
	private final FintechAccountRepository accounts;
	private final BankRepository banks;
	private final BankClient bankClient;
	private final TransactionTemplate transaction;
	private final String encKey;
	private final String hashKey;

	public AccountService(OpenBankingUserRepository users, FintechAccountRepository accounts, BankRepository banks,
			BankClient bankClient, TransactionTemplate transaction,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey) {
		this.users = users;
		this.accounts = accounts;
		this.banks = banks;
		this.bankClient = bankClient;
		this.transaction = transaction;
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

	// 거래내역 한 쪽. 거절 조건과 코드는 잔액조회와 같다
	public AccountTransactionListResponse getTransactions(String bankTranId, String fintechUseNum, LocalDate from,
			LocalDate to, Long cursor) {
		FintechAccount account = accounts.findByFintechUseNum(fintechUseNum)
				.filter(found -> found.getStatus() == FintechAccountStatus.ACTIVE)
				.orElse(null);
		if (account == null) {
			return listRejected(bankTranId, fintechUseNum, RSP_ACCOUNT_NOT_FOUND, "등록 계좌를 찾을 수 없습니다.", "", "", "");
		}
		Bank bank = banks.findById(account.getBankCodeStd()).orElseThrow();
		if (bank.getStatus() == BankStatus.MAINTENANCE) {
			return listRejected(bankTranId, fintechUseNum, RSP_BANK_ERROR, "참가은행 오류입니다.",
					bank.getBankCodeStd(), "", "은행 점검 중");
		}
		String accountNum = new AccountNumberCipher(encKey, hashKey).decrypt(account.getAccountNumEncrypted());
		BankTransactionListResponse page = bankClient.getTransactions(bank, accountNum, from, to, cursor).orElse(null);
		if (page == null) {
			return listRejected(bankTranId, fintechUseNum, RSP_BANK_ERROR, "참가은행 오류입니다.",
					bank.getBankCodeStd(), "404", "계좌를 찾을 수 없습니다.");
		}
		return listResponse(bankTranId, fintechUseNum, UserService.RSP_OK, "", bank.getBankCodeStd(), "000", "", page);
	}

	// 은행에 있는 고객 계좌를 등록 계좌로 만든다. 이미 있으면 그 계좌를 그대로 준다(여러 번 불러도 같음)
	// TODO(결정필요): 거절 rsp_code · bank_rsp_code는 모두 가안
	public AccountLinkResponse link(String userSeqNo, String bankCodeStd) {
		OpenBankingUser user = users.findById(userSeqNo).orElse(null);
		if (user == null) {
			return linkRejected(bankCodeStd, UserService.RSP_USER_NOT_FOUND, "사용자를 찾을 수 없습니다.", null);
		}
		Bank bank = banks.findById(bankCodeStd).orElse(null);
		if (bank == null) {
			return linkRejected(bankCodeStd, RSP_ACCOUNT_NOT_FOUND, "은행을 찾을 수 없습니다.", null);
		}
		// 은행 점검 확인보다 먼저 본다: trade API-TR-11(CHANGE)이 은행 A · B를 모두 부르므로, 주계좌 은행이 점검이어도 다른 은행 등록이 막히지 않게 한다
		// TODO(결정필요): 계좌가 2개 이상일 때 고르는 방법. 등록된 계좌도, 은행 목록의 같은 상태 계좌도 지금은 첫 번째(시드는 은행마다 사람당 1개)
		FintechAccount registered = accounts
				.findFirstByUserSeqNoAndBankCodeStdAndStatusOrderById(userSeqNo, bankCodeStd, FintechAccountStatus.ACTIVE)
				.orElse(null);
		if (registered != null) {
			return linked(registered, "이미 있음");
		}
		if (bank.getStatus() == BankStatus.MAINTENANCE) {
			return linkRejected(bankCodeStd, RSP_BANK_ERROR, "참가은행 오류입니다.", null);
		}
		List<BankAccountListResponse.Account> found = bankClient.getClientAccounts(bank, user.getCustomerId());
		// 은행에서 정지된 계좌도 등록한다(명세 v0.6.50, 이체 때 은행이 거절한다). 해지된 계좌는 등록하지 않는다
		BankAccountListResponse.Account chosen = Stream.of("ACTIVE", "SUSPENDED")
				.flatMap(status -> found.stream().filter(account -> status.equals(account.status())))
				.findFirst().orElse(null);
		if (chosen == null) {
			return linkRejected(bankCodeStd, RSP_BANK_ERROR, "참가은행 오류입니다.", "404");
		}

		String newFintechUseNum = newFintechUseNum();
		FintechAccount saved = saveLink(newFintechUseNum, userSeqNo, bankCodeStd, chosen);
		return linked(saved, saved.getFintechUseNum().equals(newFintechUseNum) ? "새로 만듦" : "이미 있음");
	}

	private AccountLinkResponse linked(FintechAccount account, String result) {
		String accountNum = new AccountNumberCipher(encKey, hashKey).decrypt(account.getAccountNumEncrypted());
		log.info("계좌 연결 bank={} rsp_code={} {}", account.getBankCodeStd(), UserService.RSP_OK, result);
		return new AccountLinkResponse(UserService.RSP_OK, "", null, account.getFintechUseNum(), account.getBankCodeStd(),
				UserService.mask(accountNum), account.getAccountHolderName());
	}

	// 넣기를 먼저 하고 읽는다: 동시에 온 요청은 유니크 제약에서 앞 요청의 커밋을 기다렸다가 그 줄을 읽는다
	// (먼저 읽으면 그때의 스냅숏이 굳어 앞 요청이 만든 줄이 안 보인다)
	// TODO(결정필요): 요청으로 생기는 등록 · 재활성화의 등록자 · 수정자(frst_rgtr_id · last_mdfr_id)는 지금 서비스 기본값이다. trade가 요청한 회원을 넘기는 약속이 생기면 기록한다
	private FintechAccount saveLink(String newFintechUseNum, String userSeqNo, String bankCodeStd, BankAccountListResponse.Account chosen) {
		AccountNumberCipher cipher = new AccountNumberCipher(encKey, hashKey);
		String hash = cipher.hash(chosen.accountNo());
		return transaction.execute(status -> {
			accounts.insertIfAbsent(newFintechUseNum, userSeqNo, bankCodeStd, cipher.encrypt(chosen.accountNo()), hash, chosen.holderName());
			FintechAccount account = accounts.findByUserSeqNoAndBankCodeStdAndAccountNumHash(userSeqNo, bankCodeStd, hash).orElseThrow();
			if (account.getStatus() == FintechAccountStatus.CLOSED) {
				// TODO(결정필요): 해지된 같은 계좌를 되살릴지 새 번호로 만들지. 지금은 같은 번호로 되살린다
				account.reactivate();
			}
			return account;
		});
	}

	// 24자 = 시드와 같은 앞 7자리(1202026) + 무작위 17자리. 시드의 17자리는 0으로 시작하고 여기는 1~9로 시작해 겹치지 않는다
	// 무작위끼리 겹치면 유니크 제약에 걸려 저장되지 않고 500이 된다(9경분의 1, 다시 부르면 됨)
	private static String newFintechUseNum() {
		return "1202026" + RANDOM.nextLong(10_000_000_000_000_000L, 100_000_000_000_000_000L);
	}

	private static AccountLinkResponse linkRejected(String bankCodeStd, String rspCode, String rspMessage, String bankRspCode) {
		log.info("계좌 연결 거절 bank={} rsp_code={} bank_rsp_code={}", bankCodeStd, rspCode, bankRspCode);
		return AccountLinkResponse.rejected(rspCode, rspMessage, bankRspCode);
	}

	private static AccountTransactionListResponse listRejected(String bankTranId, String fintechUseNum, String rspCode,
			String rspMessage, String bankCode, String bankRspCode, String bankRspMessage) {
		return listResponse(bankTranId, fintechUseNum, rspCode, rspMessage, bankCode, bankRspCode, bankRspMessage,
				new BankTransactionListResponse(List.of(), null));
	}

	private static AccountTransactionListResponse listResponse(String bankTranId, String fintechUseNum, String rspCode,
			String rspMessage, String bankCode, String bankRspCode, String bankRspMessage, BankTransactionListResponse page) {
		log.info("거래내역조회 bank_tran_id={} bank={} rsp_code={} bank_rsp_code={}", bankTranId, bankCode, rspCode, bankRspCode);
		ZonedDateTime now = ZonedDateTime.now(UserService.KST);
		return new AccountTransactionListResponse(UUID.randomUUID().toString(), now.format(UserService.TRAN_DTM), rspCode,
				rspMessage, bankTranId, now.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE), bankCode, bankRspCode,
				bankRspMessage, fintechUseNum, String.valueOf(page.items().size()), page.nextCursor() == null ? "N" : "Y",
				page.nextCursor() == null ? "" : page.nextCursor().toString(),
				page.items().stream().map(AccountService::toTransaction).toList());
	}

	// 은행은 UTC 시각 · 부호 있는 금액을 준다. 금결원 형식인 한국 날짜 · 시각과 입출금 구분 · 절댓값으로 바꾼다
	private static AccountTransactionListResponse.Transaction toTransaction(BankTransactionListResponse.Item item) {
		ZonedDateTime at = item.createdAt().atZone(UserService.KST);
		return new AccountTransactionListResponse.Transaction(at.format(DateTimeFormatter.ofPattern("yyyyMMdd")),
				at.format(DateTimeFormatter.ofPattern("HHmmss")), item.amount() > 0 ? "입금" : "출금", item.printContent(),
				String.valueOf(Math.abs(item.amount())), String.valueOf(item.balanceAfter()), item.bankTranId());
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
