package com.br.openbanking.service;

import com.br.openbanking.client.BankClient;
import com.br.openbanking.dto.BankTransactionRequest;
import com.br.openbanking.dto.TransferDepositRequest;
import com.br.openbanking.dto.TransferDepositResponse;
import com.br.openbanking.dto.TransferResultRequest;
import com.br.openbanking.dto.TransferResultResponse;
import com.br.openbanking.dto.TransferWithdrawRequest;
import com.br.openbanking.dto.TransferWithdrawResponse;
import com.br.openbanking.entity.Bank;
import com.br.openbanking.entity.BankStatus;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingTransaction;
import com.br.openbanking.entity.OpenBankingTransactionStatus;
import com.br.openbanking.entity.OpenBankingTransactionType;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingTransactionCommandRepository;
import com.br.openbanking.repository.OpenBankingTransactionRepository;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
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

	// TODO(결정필요): 확정 거절(404 · 410 · 422 · 423 · 429)과 결과조회의 번호 닫음(813)의 rsp_code는 명세에 없어 A0002를 쓴다(가안)
	private static final String RSP_BANK_ERROR = "A0002";

	private static final Result DUPLICATED = new Result("A0326", "거래고유번호가 중복되었습니다.", "", "");
	private static final Result ACCOUNT_MISMATCH = new Result("A0304", "핀테크이용번호 정보가 일치하지 않습니다.", "", "");
	private static final Result IN_PROGRESS = new Result("A0001", "처리 중입니다.", "400", "처리 중");
	// 결과 모름. 대장은 RECEIVED 그대로이고 trade가 이체결과조회로 확인한다
	private static final Result UNKNOWN = new Result("A0007", "처리시간이 초과되었습니다.", "", "");

	private static final DateTimeFormatter TRAN_DATE = DateTimeFormatter.BASIC_ISO_DATE;

	private static final String LIMIT_EXCEEDED = "429";
	private static final String NUMBER_CLOSED = "813";

	private final FintechAccountRepository accounts;
	private final BankRepository banks;
	private final OpenBankingTransactionRepository transactions;
	private final OpenBankingTransactionCommandRepository commands;
	private final BankClient bankClient;
	private final MockFaultService mockFaults;
	private final TransactionTemplate tx;
	private final String encKey;
	private final String hashKey;
	private final long dailyLimit;

	public TransferService(FintechAccountRepository accounts, BankRepository banks,
			OpenBankingTransactionRepository transactions, OpenBankingTransactionCommandRepository commands, BankClient bankClient,
			Optional<MockFaultService> mockFaults, PlatformTransactionManager transactionManager,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey,
			@Value("${openbanking.withdraw-daily-limit}") long dailyLimit) {
		this.accounts = accounts;
		this.banks = banks;
		this.transactions = transactions;
		this.commands = commands;
		this.bankClient = bankClient;
		// local · dev가 아니면 null
		this.mockFaults = mockFaults.orElse(null);
		// 사용자 줄을 잠근 뒤의 합계 조회가 앞 요청의 커밋을 볼 수 있어야 한다
		this.tx = new TransactionTemplate(transactionManager);
		this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
		this.encKey = encKey;
		this.hashKey = hashKey;
		this.dailyLimit = dailyLimit;
	}

	public TransferWithdrawResponse withdraw(TransferWithdrawRequest request, String mockFault) {
		MockFaultService.Fault fault = parseFault(mockFault);
		String bankTranId = request.bankTranId();
		Target target = findTarget(bankTranId, request.fintechUseNum(), "113");
		if (target.refusal() != null) {
			return response(request, target.bankCode(), target.refusal(), "");
		}
		String accountNum = decrypt(target.account());
		long amount = Long.parseLong(request.tranAmt());
		Receipt receipt = commitReceipt("출금이체", bankTranId, target.bankCode(),
				() -> receiveWithdraw(bankTranId, target.account(), amount));
		if (receipt == null) {
			return response(request, target.bankCode(), DUPLICATED, "");
		}
		// TODO(결정필요): wd_limit_remain_amt는 접수 때 계산한 남은 한도(거절이면 이번 금액을 뺀 합계로 계산)이고, 한도를 계산하지 않은 응답은 빈 값이다(가안)
		if (!receipt.accepted()) {
			return response(request, target.bankCode(), confirmed(OpenBankingTransactionType.WITHDRAW, LIMIT_EXCEEDED),
					String.valueOf(receipt.remainingLimit()));
		}
		Result result = send(fault, "출금이체", bankTranId, target.bankCode(), OpenBankingTransactionType.WITHDRAW,
				() -> bankClient.withdraw(target.bank(), accountNum, new BankTransactionRequest(bankTranId, amount,
						request.wdPrintContent(), request.dpsPrintContent())));
		// 거절된 출금은 한도에서 빠지므로 이번 금액을 돌려놓는다(429와 같은 계산)
		long remain = receipt.remainingLimit() + (result.rspCode().equals(RSP_BANK_ERROR) ? amount : 0);
		return response(request, target.bankCode(), result, String.valueOf(remain));
	}

	// 입금 · 반환. 하루 한도가 없어 사용자 줄을 잠그지 않는다
	public TransferDepositResponse deposit(TransferDepositRequest request, String mockFault) {
		MockFaultService.Fault fault = parseFault(mockFault);
		TransferDepositRequest.Item item = request.reqList().getFirst();
		String bankTranId = item.bankTranId();
		Target target = findTarget(bankTranId, item.fintechUseNum(), "143");
		if (target.refusal() != null) {
			return response(item, target.bankCode(), target.refusal());
		}
		FintechAccount account = target.account();
		String accountNum = decrypt(account);
		long amount = Long.parseLong(item.tranAmt());
		Boolean received = commitReceipt("입금이체", bankTranId, target.bankCode(), () -> {
			commands.insertReceived(bankTranId, OpenBankingTransactionType.DEPOSIT, account.getUserSeqNo(),
					account.getFintechUseNum(), amount);
			return true;
		});
		if (received == null) {
			return response(item, target.bankCode(), DUPLICATED);
		}
		Result result = send(fault, "입금이체", bankTranId, target.bankCode(), OpenBankingTransactionType.DEPOSIT,
				() -> bankClient.deposit(target.bank(), accountNum, new BankTransactionRequest(bankTranId, amount,
						item.printContent(), request.wdPrintContent())));
		return response(item, target.bankCode(), result);
	}

	// 이체 결과. 확정되지 않았으면 A0001 + 400이고, 부른 쪽이 나중에 다시 묻는다
	public TransferResultResponse inquireResult(TransferResultRequest request) {
		TransferResultRequest.Item item = request.reqList().getFirst();
		Result result = findResult(item.orgBankTranId(), request.checkType().equals("1")
				? OpenBankingTransactionType.WITHDRAW : OpenBankingTransactionType.DEPOSIT, Long.parseLong(item.orgTranAmt()));
		log.info("이체결과조회 bank_tran_id={} rsp_code={} bank_rsp_code={}", item.orgBankTranId(), result.rspCode(),
				result.bankRspCode());
		return new TransferResultResponse(ZonedDateTime.now(UserService.KST).format(UserService.TRAN_DTM), result.rspCode(),
				result.rspMessage(), "1", List.of(new TransferResultResponse.Item(item.tranNo(), item.orgBankTranId(),
						item.orgBankTranDate(), result.bankRspCode(), result.bankRspMessage(), item.orgTranAmt())));
	}

	private Result findResult(String bankTranId, OpenBankingTransactionType type, long amount) {
		OpenBankingTransaction transaction = transactions.findById(bankTranId).orElse(null);
		if (transaction == null) {
			// 813을 답하기 전에 번호를 막아야 늦게 온 이체가 돈을 움직이지 못한다. INSERT 한 문장이라 돌아오면 커밋돼 있다
			try {
				commands.insertClosed(bankTranId, type, amount, RSP_BANK_ERROR);
				return confirmed(type, NUMBER_CLOSED);
			} catch (DuplicateKeyException e) {
				// 그 사이 이체가 접수됐거나 다른 조회가 먼저 닫았다
				transaction = transactions.findById(bankTranId).orElseThrow();
			} catch (PessimisticLockingFailureException e) {
				log.warn("이체결과조회 번호 닫기 잠금 실패 bank_tran_id={}", bankTranId);
				return IN_PROGRESS;
			}
		}
		// TODO(결정필요): 원거래의 종류 · 금액이 대장과 다를 때의 응답이 명세에 없다. 확정으로 답하면 다른 거래의 결과를 주게 되어 처리 중으로 답한다(가안)
		// 날짜는 비교하지 않는다. trade가 보낸 시각과 접수 시각이 한국 0시를 걸치면 같은 거래도 하루 다르다
		if (transaction.getType() != type || transaction.getTranAmt() != amount) {
			log.warn("이체결과조회의 거래 종류나 금액이 접수 대장과 다르다 bank_tran_id={}", bankTranId);
			return IN_PROGRESS;
		}
		if (transaction.getStatus() != OpenBankingTransactionStatus.RECEIVED) {
			return confirmed(type, transaction.getBankRspCode());
		}
		// 방금 접수한 번호는 은행 호출이 아직 진행 중일 수 있어 닫지 않는다
		return commands.isReceivedLongAgo(bankTranId) ? settle(transaction) : IN_PROGRESS;
	}

	// 은행에 결과를 물어 확정한다. 돈을 새로 움직이지 않으므로 등록이 해지됐거나 은행이 점검 중이어도 부른다
	private Result settle(OpenBankingTransaction transaction) {
		String bankTranId = transaction.getBankTranId();
		// 접수 줄의 등록 계좌와 은행은 외래 키라 반드시 있다
		FintechAccount account = accounts.findByFintechUseNum(transaction.getFintechUseNum()).orElseThrow();
		Bank bank = banks.findById(account.getBankCodeStd()).orElseThrow();
		String bankRspCode;
		try {
			bankRspCode = bankClient.settle(bank, bankTranId);
		} catch (ResponseStatusException e) {
			if (e.getStatusCode() != HttpStatus.SERVICE_UNAVAILABLE) {
				log.error("이체결과조회 은행 설정 오류, 접수 상태로 남음 bank_tran_id={} bank={}", bankTranId, bank.getBankCodeStd());
				throw e;
			}
			return IN_PROGRESS;
		}
		OpenBankingTransactionStatus status = switch (bankRspCode) {
			case "000" -> OpenBankingTransactionStatus.SUCCEEDED;
			case "404", "410", "422", "423" -> OpenBankingTransactionStatus.REJECTED;
			case NUMBER_CLOSED -> OpenBankingTransactionStatus.CLOSED;
			case "400" -> null;
			case null, default -> {
				log.warn("은행 확정 응답 코드가 없거나 모르는 값이다 bank_tran_id={} bank={}", bankTranId, bank.getBankCodeStd());
				yield null;
			}
		};
		if (status == null) {
			return IN_PROGRESS;
		}
		Result result = confirmed(transaction.getType(), bankRspCode);
		if (finish(bankTranId, status, result.rspCode(), bankRspCode)) {
			return result;
		}
		// 다른 처리가 먼저 확정했다. 다음 조회와 답이 같도록 저장된 결과로 답한다
		return confirmed(transaction.getType(), transactions.findById(bankTranId).orElseThrow().getBankRspCode());
	}

	// 접수 전에 돌려보낼 요청인지 본다. 돌려보내면 대장 줄도 은행 호출도 없다
	private Target findTarget(String bankTranId, String fintechUseNum, String maintenanceCode) {
		// 이미 접수한 번호에 「점검」 · 「등록 계좌 없음」으로 답하면 trade가 결과 모르는 이체를 실패로 볼 수 있어 가장 먼저 본다
		// 동시에 온 같은 번호는 이 확인을 함께 지나갈 수 있어, 접수 INSERT의 중복 키 처리가 마지막으로 막는다
		if (transactions.existsById(bankTranId)) {
			return new Target(null, null, DUPLICATED);
		}
		FintechAccount account = accounts.findByFintechUseNum(fintechUseNum)
				.filter(found -> found.getStatus() == FintechAccountStatus.ACTIVE)
				.orElse(null);
		if (account == null) {
			return new Target(null, null, ACCOUNT_MISMATCH);
		}
		// 은행은 외래 키라 반드시 있다
		Bank bank = banks.findById(account.getBankCodeStd()).orElseThrow();
		return new Target(account, bank,
				bank.getStatus() == BankStatus.MAINTENANCE ? rejected(maintenanceCode, "은행 점검 중") : null);
	}

	// refusal이 있으면 접수하지 않고 그대로 답한다
	private record Target(FintechAccount account, Bank bank, Result refusal) {

		String bankCode() {
			return bank == null ? "" : bank.getBankCodeStd();
		}

	}

	// 접수하기 전에 푼다. 암호화 키 설정이 틀렸을 때 RECEIVED 줄만 남지 않게 한다
	private String decrypt(FintechAccount account) {
		return new AccountNumberCipher(encKey, hashKey).decrypt(account.getAccountNumEncrypted());
	}

	// 접수를 커밋한다. 같은 번호가 먼저 접수됐으면 null
	private <T> T commitReceipt(String kind, String bankTranId, String bankCode, Supplier<T> receive) {
		try {
			return tx.execute(status -> receive.get());
		} catch (DuplicateKeyException e) {
			return null;
		} catch (PessimisticLockingFailureException e) {
			// TODO(결정필요): 잠금을 제때 얻지 못했을 때(출금은 사용자 줄 1초)의 응답. 저장한 것이 없어 503으로 답한다(가안)
			log.warn("{} 접수 잠금 실패 bank_tran_id={} bank={}", kind, bankTranId, bankCode);
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
	}

	private MockFaultService.Fault parseFault(String mockFault) {
		return mockFaults == null ? null : mockFaults.parse(mockFault);
	}

	// 접수한 이체를 은행에 보낸다. 장애 시연이면 접수를 커밋한 뒤인 여기서만 장애를 낸다
	private Result send(MockFaultService.Fault fault, String kind, String bankTranId, String bankCode,
			OpenBankingTransactionType type, Supplier<String> call) {
		if (fault == null) {
			return callBank(kind, bankTranId, bankCode, type, call);
		}
		log.warn("장애 시연 bank_tran_id={} fault={}", bankTranId, fault);
		switch (fault) {
			case REJECT -> {
				return callBank(kind, bankTranId, bankCode, type, () -> "422");
			}
			case NO_RESPONSE_BEFORE -> {
			}
			case NO_RESPONSE_AFTER -> callBank(kind, bankTranId, bankCode, type, call);
			case LATE -> mockFaults.callLate(bankTranId, () -> callBank(kind, bankTranId, bankCode, type, call));
		}
		mockFaults.delayAnswer();
		return UNKNOWN;
	}

	// 은행을 한 번 부르고 결과를 나눠, 확정된 것만 대장에 저장한다
	private Result callBank(String kind, String bankTranId, String bankCode, OpenBankingTransactionType type,
			Supplier<String> call) {
		String bankRspCode;
		try {
			bankRspCode = call.get();
		} catch (ResponseStatusException e) {
			if (e.getStatusCode() != HttpStatus.SERVICE_UNAVAILABLE) {
				log.error("{} 은행 설정 오류, 접수 상태로 남음 bank_tran_id={} bank={}", kind, bankTranId, bankCode);
				throw e;
			}
			return UNKNOWN;
		}
		return switch (bankRspCode) {
			case "000" -> {
				finish(bankTranId, OpenBankingTransactionStatus.SUCCEEDED, UserService.RSP_OK, bankRspCode);
				yield confirmed(type, bankRspCode);
			}
			case "404", "410", "422", "423" -> {
				finish(bankTranId, OpenBankingTransactionStatus.REJECTED, RSP_BANK_ERROR, bankRspCode);
				yield confirmed(type, bankRspCode);
			}
			case "400", "409" -> {
				// 409는 같은 번호를 은행이 다른 내용으로 이미 처리한 것이라 원래 나면 안 된다. 거절로 보지 않고 결과조회에 맡긴다
				if (bankRspCode.equals("409")) {
					log.warn("은행이 같은 번호를 다른 내용으로 알고 있다 bank_tran_id={} bank={}", bankTranId, bankCode);
				}
				yield IN_PROGRESS;
			}
			case NUMBER_CLOSED -> {
				// 결과조회가 먼저 번호를 닫았다. 돈은 움직이지 않았고 대장도 결과조회가 정한다
				log.info("닫힌 번호로 은행에 늦게 도착했다 bank_tran_id={} bank={}", bankTranId, bankCode);
				yield UNKNOWN;
			}
			case null, default -> {
				// 모르는 값을 거절로 보면 이미 움직인 돈을 놓칠 수 있다
				log.warn("은행 응답 코드가 없거나 모르는 값이다 bank_tran_id={} bank={}", bankTranId, bankCode);
				yield UNKNOWN;
			}
		};
	}

	// 출금 접수. 한도를 넘어도 커밋한다: 같은 번호가 다시 와도 새로 접수되지 않는다
	private Receipt receiveWithdraw(String bankTranId, FintechAccount account, long amount) {
		// 잠금이 없으면 동시에 온 두 출금이 같은 합계를 보고 둘 다 통과한다
		commands.lockUser(account.getUserSeqNo());
		commands.insertReceived(bankTranId, OpenBankingTransactionType.WITHDRAW, account.getUserSeqNo(),
				account.getFintechUseNum(), amount);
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

	// 이미 확정됐으면 저장하지 않고 false
	private boolean finish(String bankTranId, OpenBankingTransactionStatus status, String rspCode, String bankRspCode) {
		boolean saved = commands.finish(bankTranId, status, rspCode, bankRspCode);
		if (!saved) {
			log.warn("다른 처리가 먼저 확정해 결과를 덮어쓰지 않았다 bank_tran_id={} bank_rsp_code={}", bankTranId, bankRspCode);
		}
		return saved;
	}

	private record Result(String rspCode, String rspMessage, String bankRspCode, String bankRspMessage) {
	}

	// 대장에 저장하는 은행 응답 코드의 답. 이체와 결과조회가 함께 써서 언제 물어도 답이 같다
	private static Result confirmed(OpenBankingTransactionType type, String bankRspCode) {
		return switch (bankRspCode) {
			case "000" -> new Result(UserService.RSP_OK, "", bankRspCode, "");
			case "404" -> rejected(bankRspCode, "계좌를 찾을 수 없습니다.");
			case "410" -> rejected(bankRspCode, "해지된 계좌입니다.");
			// 은행은 입금에서 잔액을 보지 않는다. 입금의 422는 내부 계정처럼 입금할 수 없는 계좌다
			case "422" -> rejected(bankRspCode,
					type == OpenBankingTransactionType.WITHDRAW ? "잔액이 부족합니다." : "입금할 수 없는 계좌입니다.");
			case "423" -> rejected(bankRspCode, "정지된 계좌입니다.");
			case LIMIT_EXCEEDED -> rejected(bankRspCode, "하루 출금 한도를 넘었습니다.");
			case NUMBER_CLOSED -> rejected(bankRspCode, "처리되지 않은 거래라 번호를 닫았습니다.");
			// DB 제약(ck_opbk_dlng_rspns)이 막아 저장될 수 없는 값이다
			default -> throw new IllegalStateException("접수 대장에 있을 수 없는 은행 응답 코드다");
		};
	}

	private static Result rejected(String bankRspCode, String bankRspMessage) {
		return new Result(RSP_BANK_ERROR, "참가은행 오류입니다.", bankRspCode, bankRspMessage);
	}

	private static TransferWithdrawResponse response(TransferWithdrawRequest request, String bankCode, Result result,
			String remain) {
		logResult("출금이체", request.bankTranId(), bankCode, result, request.tranAmt());
		ZonedDateTime now = ZonedDateTime.now(UserService.KST);
		return new TransferWithdrawResponse(now.format(UserService.TRAN_DTM), result.rspCode(), result.rspMessage(),
				request.bankTranId(), now.toLocalDate().format(TRAN_DATE), result.bankRspCode().equals("113") ? bankCode : null,
				result.bankRspCode(), result.bankRspMessage(), request.tranAmt(), remain);
	}

	private static TransferDepositResponse response(TransferDepositRequest.Item item, String bankCode, Result result) {
		logResult("입금이체", item.bankTranId(), bankCode, result, item.tranAmt());
		ZonedDateTime now = ZonedDateTime.now(UserService.KST);
		return new TransferDepositResponse(now.format(UserService.TRAN_DTM), result.rspCode(), result.rspMessage(), "1",
				List.of(new TransferDepositResponse.Item(item.tranNo(), item.bankTranId(), now.toLocalDate().format(TRAN_DATE),
						result.bankRspCode().equals("143") ? bankCode : null, result.bankRspCode(),
						result.bankRspMessage(), item.tranAmt())));
	}

	private static void logResult(String kind, String bankTranId, String bankCode, Result result, String amount) {
		log.info("{} bank_tran_id={} bank={} rsp_code={} bank_rsp_code={} tran_amt={}", kind, bankTranId, bankCode,
				result.rspCode(), result.bankRspCode(), amount);
	}

}
