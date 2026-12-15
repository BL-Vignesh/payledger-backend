package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Merchant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for {@code payledger.merchant}.
 */
public interface MerchantRepository extends JpaRepository<Merchant, Long> {

    List<Merchant> findByStatusOrderByIdAsc(String status);

    Optional<Merchant> findByIdAndStatus(Long id, String status);

    Optional<Merchant> findFirstByOwnerUserIdOrderByIdAsc(Long ownerUserId);
}
