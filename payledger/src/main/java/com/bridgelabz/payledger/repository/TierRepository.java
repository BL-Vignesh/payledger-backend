package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.Tier;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence operations for {@code payledger.tier}.
 */
public interface TierRepository extends JpaRepository<Tier, String> {
}
