package com.br.openbanking.repository;

import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface FintechAccountRepository extends JpaRepository<FintechAccount, Long> {

	// 핀테크이용번호는 전체에서 유일하다(uk_fntc_bacnt_fntc_utztn_no)
	Optional<FintechAccount> findByFintechUseNum(String fintechUseNum);

	List<FintechAccount> findByUserSeqNoAndStatusOrderById(String userSeqNo, FintechAccountStatus status);

	Optional<FintechAccount> findFirstByUserSeqNoAndBankCodeStdAndStatusOrderById(String userSeqNo, String bankCodeStd, FintechAccountStatus status);

	// 같은 사용자 · 은행 · 계좌는 하나뿐이다(uk_fntc_bacnt_user_bank_bacnt)
	Optional<FintechAccount> findByUserSeqNoAndBankCodeStdAndAccountNumHash(String userSeqNo, String bankCodeStd, String accountNumHash);

	// 유니크 제약에 걸리면 아무것도 바꾸지 않는다. save()로 넣으면 충돌 때 Hibernate가 사용자 번호가 든 DB 오류 문장을 로그에 남긴다
	@Modifying
	@Query(nativeQuery = true, value = """
			insert into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm, stts_cd)
			values (:fintechUseNum, :userSeqNo, :bankCodeStd, :accountNumEncrypted, :accountNumHash, :accountHolderName, 'ACTIVE')
			on duplicate key update sn = sn""")
	void insertIfAbsent(String fintechUseNum, String userSeqNo, String bankCodeStd, byte[] accountNumEncrypted,
			String accountNumHash, String accountHolderName);

}
