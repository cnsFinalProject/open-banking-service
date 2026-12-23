package com.br.openbanking.service;

import com.br.openbanking.dto.UserInfoResponse;
import com.br.openbanking.dto.UserLookupResponse;
import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import com.br.openbanking.entity.OpenBankingUser;
import com.br.openbanking.repository.BankRepository;
import com.br.openbanking.repository.FintechAccountRepository;
import com.br.openbanking.repository.OpenBankingUserRepository;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 오픈뱅킹 사용자 조회. 이름 · 계좌번호 · 핀테크이용번호는 로그 · 예외에 남기지 않는다
@Service
public class UserService {

	static final String RSP_OK = "A0000";
	// TODO(결정필요): 사용자를 찾지 못했을 때의 rsp_code(가안). 부르는 쪽은 A0000만 성공으로 본다
	static final String RSP_USER_NOT_FOUND = "A0999";

	private static final DateTimeFormatter TRAN_DTM = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS", Locale.ROOT);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final OpenBankingUserRepository users;
	private final FintechAccountRepository accounts;
	private final BankRepository banks;
	private final String encKey;
	private final String hashKey;

	public UserService(OpenBankingUserRepository users, FintechAccountRepository accounts, BankRepository banks,
			@Value("${openbanking.account.enc-key:}") String encKey,
			@Value("${openbanking.account.hash-key:}") String hashKey) {
		this.users = users;
		this.accounts = accounts;
		this.banks = banks;
		this.encKey = encKey;
		this.hashKey = hashKey;
	}

	@Transactional(readOnly = true)
	public UserInfoResponse getUserInfo(String userSeqNo) {
		String apiTranId = UUID.randomUUID().toString();
		String apiTranDtm = ZonedDateTime.now(KST).format(TRAN_DTM);
		OpenBankingUser user = users.findById(userSeqNo).orElse(null);
		if (user == null) {
			return new UserInfoResponse(apiTranId, apiTranDtm, RSP_USER_NOT_FOUND, "사용자를 찾을 수 없습니다.",
					null, null, null, null);
		}
		// 시드가 이미 있으면 키 없이도 서버가 뜨므로 생성자가 아니라 쓸 때 만든다
		AccountNumberCipher cipher = new AccountNumberCipher(encKey, hashKey);
		List<UserInfoResponse.Account> list = accounts
				.findByUserSeqNoAndStatusOrderById(user.getUserSeqNo(), FintechAccountStatus.ACTIVE).stream()
				.map(account -> toResponse(account, cipher))
				.toList();
		return new UserInfoResponse(apiTranId, apiTranDtm, RSP_OK, "", user.getUserSeqNo(), user.getUserName(),
				String.valueOf(list.size()), list);
	}

	@Transactional(readOnly = true)
	public UserLookupResponse lookup(String userName) {
		// DB 비교는 대소문자 · 끝 공백을 같게 볼 수 있어 글자까지 같은지 다시 본다
		List<OpenBankingUser> found = users.findByUserName(userName).stream()
				.filter(user -> user.getUserName().equals(userName))
				.toList();
		if (found.size() != 1) {
			return new UserLookupResponse(RSP_USER_NOT_FOUND, "사용자를 한 명으로 찾을 수 없습니다.", null);
		}
		return new UserLookupResponse(RSP_OK, "", found.getFirst().getUserSeqNo());
	}

	private UserInfoResponse.Account toResponse(FintechAccount account, AccountNumberCipher cipher) {
		// 은행은 외래 키라 반드시 있다
		String bankName = banks.findById(account.getBankCodeStd()).orElseThrow().getBankName();
		return new UserInfoResponse.Account(account.getFintechUseNum(), account.getBankCodeStd(), bankName,
				mask(cipher.decrypt(account.getAccountNumEncrypted())), account.getAccountHolderName(), "P", "Y", "Y");
	}

	// 앞 3자리 · 끝 3자리만 남긴다. API 명세 AccountView.maskedNumber 예시(110-***-***890)와 같은 모양
	static String mask(String accountNum) {
		return accountNum.replaceAll("(?<=.{3})\\d(?=.{3})", "*");
	}

}
