package com.br.openbanking.repository;

import com.br.openbanking.entity.Bank;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankRepository extends JpaRepository<Bank, String> {

	List<Bank> findAllByOrderByBankCodeStd();

}
