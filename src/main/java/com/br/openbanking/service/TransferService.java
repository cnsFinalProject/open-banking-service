package com.br.openbanking.service;

import com.br.openbanking.client.BankClient;
import com.br.openbanking.dto.BankWithdrawRequest;
import com.br.openbanking.dto.TransferWithdrawRequest;
import com.br.openbanking.dto.TransferWithdrawResponse;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingTransactionStatus;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingTransactionCommandRepository;
import com.br.openbanking.repository.OpenBankingTransactionRepository;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

// 이체. 접수를 먼저 커밋하고(P1) 트랜잭션 밖에서 은행을 한 번만 부른다. 답이 없으면 결과 모름으로 두고 다시 보내지 않는다(P2)
// 로그에는 bank_tran_id · 은행 코드 · 결과 코드 · 금액만 남긴다. 계좌번호 · 이름 · 적요 · 핀테크이용번호 · 사용자 번호는 남기지 않는다
@Slf4j
@Service
public class TransferService {

	// TODO(결정필요): 확정 거절(404 · 410 · 422 · 423 · 429)의 rsp_code는 명세에 없어 A0002를 쓴다(가안)
	private static final String RSP_BANK_ERROR = "A0002";
	private static final String RSP_IN_PROGRESS = "A0001";
	private static final String RSP_TIMEOUT = "A0007";
	private static final String RSP_ACCOUNT_MISMATCH = "A0304";
	private static final String RSP_DUPLICATE = "A0326";

	private static final String LIMIT_EXCEEDED = "429";

	private final FintechAccountRepository accounts;
	private final BankRepository banks;
	private final OpenBankingTransactionRepository transactions;
	private final OpenBankingTransactionCommandRepository commands;
	private final BankClient bankClient;
	private final TransactionTemplate tx;
	private final String encKey;
	private final String hashKey;
	private final long dailyLimit;

	public TransferService(FintechAccountRepository accounts, BankRepository banks,
			OpenBankingTransactionRepository transactions, OpenBankingTransactionCommandRepository commands, BankClient bankClient,
			PlatformTransactionManager transactionManager,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey,
			@Value("${openbanking.withdraw-daily-limit}") long dailyLimit) {
		this.accounts = accounts;
		this.banks = banks;
		this.transactions = transactions;
		this.commands = commands;
		this.bankClient = bankClient;
		// 사용자 줄을 잠근 뒤의 합계 조회가 앞 요청의 커밋을 볼 수 있어야 한다
		this.tx = new TransactionTemplate(transactionManager);
		this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
		this.encKey = encKey;
		this.hashKey = hashKey;
		this.dailyLimit = dailyLimit;
	}

	public TransferWithdrawResponse withdraw(TransferWithdrawRequest request) {
		// 이미 접수한 번호에 「점검」 · 「등록 계좌 없음」으로 답하면 trade가 결과 모르는 출금을 실패로 볼 수 있어 가장 먼저 본다
		// 동시에 온 같은 번호는 이 확인을 함께 지나갈 수 있어, 아래 INSERT의 중복 키 처리가 마지막으로 막는다
		if (transactions.existsById(request.bankTranId())) {
			return duplicated(request, "");
		}
		FintechAccount account = accounts.findByFintechUseNum(request.fintechUseNum())
				.filter(found -> found.getStatus() == FintechAccountStatus.ACTIVE)
				.orElse(null);
		if (account == null) {
			return response(request, "", RSP_ACCOUNT_MISMATCH, "핀테크이용번호 정보가 일치하지 않습니다.", "", "", "");
		}
		// 은행은 외래 키라 반드시 있다
		Bank bank = banks.findById(account.getBankCodeStd()).orElseThrow();
		String bankCode = bank.getBankCodeStd();
		if (bank.getStatus() == BankStatus.MAINTENANCE) {
			return response(request, bankCode, RSP_BANK_ERROR, "참가은행 오류입니다.", "113", "은행 점검 중", "");
		}
		// 접수하기 전에 푼다. 암호화 키 설정이 틀렸을 때 RECEIVED 줄만 남지 않게 한다
		String accountNum = new AccountNumberCipher(encKey, hashKey).decrypt(account.getAccountNumEncrypted());
		long amount = Long.parseLong(request.tranAmt());

		Receipt receipt;
		try {
			receipt = tx.execute(status -> receive(request.bankTranId(), account, amount));
		} catch (DuplicateKeyException e) {
			return duplicated(request, bankCode);
		} catch (PessimisticLockingFailureException e) {
			// TODO(결정필요): 사용자 줄을 1초 안에 잠그지 못했을 때의 응답. 저장한 것이 없어 503으로 답한다(가안)
			log.warn("출금이체 접수 잠금 실패 bank_tran_id={} bank={}", request.bankTranId(), bankCode);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		// TODO(결정필요): wd_limit_remain_amt는 접수 때 계산한 남은 한도(거절이면 이번 금액을 뺀 합계로 계산)이고, 한도를 계산하지 않은 응답은 빈 값이다(가안)
		String remain = String.valueOf(receipt.remainingLimit());
		if (!receipt.accepted()) {
			return rejected(request, bankCode, LIMIT_EXCEEDED, remain);
		}

		String bankRspCode;
		try {
			bankRspCode = bankClient.withdraw(bank, accountNum, new BankWithdrawRequest(request.bankTranId(), amount,
					request.wdPrintContent(), request.dpsPrintContent()));
		} catch (ResponseStatusException e) {
			if (e.getStatusCode() != HttpStatus.SERVICE_UNAVAILABLE) {
				log.error("출금이체 은행 설정 오류, 접수 상태로 남음 bank_tran_id={} bank={}", request.bankTranId(), bankCode);
				throw e;
			}
			return unknown(request, bankCode, remain);
		}
		return switch (bankRspCode) {
			case "000" -> {
				finish(request.bankTranId(), OpenBankingTransactionStatus.SUCCEEDED, UserService.RSP_OK, bankRspCode);
				yield response(request, bankCode, UserService.RSP_OK, "", bankRspCode, "", remain);
			}
			case "404", "410", "422", "423" -> {
				finish(request.bankTranId(), OpenBankingTransactionStatus.REJECTED, RSP_BANK_ERROR, bankRspCode);
				// 거절된 출금은 한도에서 빠지므로 이번 금액을 돌려놓는다(429와 같은 계산)
				yield rejected(request, bankCode, bankRspCode, String.valueOf(receipt.remainingLimit() + amount));
			}
			case "400", "409" -> {
				// 409는 같은 번호를 은행이 다른 내용으로 이미 처리한 것이라 원래 나면 안 된다. 거절로 보지 않고 결과조회에 맡긴다
				if (bankRspCode.equals("409")) {
					log.warn("은행이 같은 번호를 다른 내용으로 알고 있다 bank_tran_id={} bank={}", request.bankTranId(), bankCode);
				}
				yield response(request, bankCode, RSP_IN_PROGRESS, "처리 중입니다.", "400", "처리 중", remain);
			}
			case null, default -> {
				// 모르는 값을 거절로 보면 이미 나간 돈을 놓칠 수 있다
				log.warn("은행 응답 코드가 없거나 모르는 값이다 bank_tran_id={} bank={}", request.bankTranId(), bankCode);
				yield unknown(request, bankCode, remain);
			}
		};
	}

	// 접수. 한도를 넘어도 커밋한다: 같은 번호가 다시 와도 새로 접수되지 않는다
	private Receipt receive(String bankTranId, FintechAccount account, long amount) {
		// 잠금이 없으면 동시에 온 두 출금이 같은 합계를 보고 둘 다 통과한다
		commands.lockUser(account.getUserSeqNo());
		commands.insertReceivedWithdraw(bankTranId, account.getUserSeqNo(), account.getFintechUseNum(), amount);
		long total = commands.sumWithdrawalsOfSameDay(bankTranId);
		if (total <= dailyLimit) {
			return new Receipt(true, dailyLimit - total);
		}
		commands.finish(bankTranId, OpenBankingTransactionStatus.REJECTED, RSP_BANK_ERROR, LIMIT_EXCEEDED);
		// 한도 설정을 낮추면 이미 나간 합계가 한도보다 클 수 있다
		return new Receipt(false, Math.max(0, dailyLimit - (total - amount)));
	}

	private record Receipt(boolean accepted, long remainingLimit) {
	}

	private void finish(String bankTranId, OpenBankingTransactionStatus status, String rspCode, String bankRspCode) {
		if (!commands.finish(bankTranId, status, rspCode, bankRspCode)) {
			log.warn("다른 처리가 먼저 확정해 결과를 덮어쓰지 않았다 bank_tran_id={} bank_rsp_code={}", bankTranId, bankRspCode);
		}
	}

	private static TransferWithdrawResponse duplicated(TransferWithdrawRequest request, String bankCode) {
		return response(request, bankCode, RSP_DUPLICATE, "거래고유번호가 중복되었습니다.", "", "", "");
	}

	private static TransferWithdrawResponse rejected(TransferWithdrawRequest request, String bankCode,
			String bankRspCode, String remain) {
		String message = switch (bankRspCode) {
			case "404" -> "계좌를 찾을 수 없습니다.";
			case "410" -> "해지된 계좌입니다.";
			case "422" -> "잔액이 부족합니다.";
			case "423" -> "정지된 계좌입니다.";
			case LIMIT_EXCEEDED -> "하루 출금 한도를 넘었습니다.";
			default -> throw new IllegalArgumentException("거절 코드가 아니다");
		};
		return response(request, bankCode, RSP_BANK_ERROR, "참가은행 오류입니다.", bankRspCode, message, remain);
	}

	// 결과 모름. 대장은 RECEIVED 그대로이고 trade가 이체결과조회로 확인한다
	private static TransferWithdrawResponse unknown(TransferWithdrawRequest request, String bankCode, String remain) {
		return response(request, bankCode, RSP_TIMEOUT, "처리시간이 초과되었습니다.", "", "", remain);
	}

	private static TransferWithdrawResponse response(TransferWithdrawRequest request, String bankCode, String rspCode,
			String rspMessage, String bankRspCode, String bankRspMessage, String remain) {
		log.info("출금이체 bank_tran_id={} bank={} rsp_code={} bank_rsp_code={} tran_amt={}", request.bankTranId(), bankCode,
				rspCode, bankRspCode, request.tranAmt());
		ZonedDateTime now = ZonedDateTime.now(UserService.KST);
		return new TransferWithdrawResponse(now.format(UserService.TRAN_DTM), rspCode, rspMessage, request.bankTranId(),
				now.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE), bankRspCode.equals("113") ? bankCode : null,
				bankRspCode, bankRspMessage, request.tranAmt(), remain);
	}

}
