package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.KnownPayee;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for {@code payledger.known_payee}.
 */
public interface KnownPayeeRepository extends JpaRepository<KnownPayee, KnownPayee.KnownPayeeId> {

    Optional<KnownPayee> findByUserIdAndPayeeAccountId(Long userId, Long payeeAccountId);

    List<KnownPayee> findByUserId(Long userId);
}
