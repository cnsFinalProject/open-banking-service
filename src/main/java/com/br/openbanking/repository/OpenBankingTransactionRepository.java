package com.br.openbanking.repository;

import com.br.openbanking.entity.OpenBankingTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OpenBankingTransactionRepository extends JpaRepository<OpenBankingTransaction, String> {
}
