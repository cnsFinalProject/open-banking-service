package com.br.openbanking.repository;

import com.br.openbanking.entity.FintechAccount;
import com.br.openbanking.entity.FintechAccountStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FintechAccountRepository extends JpaRepository<FintechAccount, Long> {

	// 핀테크이용번호는 전체에서 유일하다(uk_fntc_bacnt_fntc_utztn_no)
	Optional<FintechAccount> findByFintechUseNum(String fintechUseNum);

	List<FintechAccount> findByUserSeqNoAndStatusOrderById(String userSeqNo, FintechAccountStatus status);

}
