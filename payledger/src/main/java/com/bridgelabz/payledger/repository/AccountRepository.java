package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for {@code payledger.account}.
 */
public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByOwnerTypeAndOwnerIdAndType(String ownerType, Long ownerId, String type);

    List<Account> findByOwnerTypeAndOwnerIdInAndType(String ownerType, Collection<Long> ownerIds, String type);

    Optional<Account> findByAccountNo(String accountNo);
}
