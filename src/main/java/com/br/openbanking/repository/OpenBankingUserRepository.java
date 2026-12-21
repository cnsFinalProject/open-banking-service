package com.br.openbanking.repository;

import com.br.openbanking.entity.OpenBankingUser;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OpenBankingUserRepository extends JpaRepository<OpenBankingUser, String> {
}
