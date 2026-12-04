package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Persistence operations for {@code payledger.account}.
 */
public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByOwnerTypeAndOwnerIdAndType(String ownerType, Long ownerId, String type);

    Optional<Account> findByAccountNo(String accountNo);
}
