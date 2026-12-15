package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.FraudCase;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence operations for {@code payledger.fraud_case}.
 */
public interface FraudCaseRepository extends JpaRepository<FraudCase, Long> {
}
