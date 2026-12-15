package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.StatementRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Persistence operations for {@code payledger.statement_request}.
 */
public interface StatementRequestRepository extends JpaRepository<StatementRequest, Long> {

    Page<StatementRequest> findByUserIdOrderByRequestedAtDescIdDesc(Long userId, Pageable pageable);

    Optional<StatementRequest> findByIdAndUserId(Long id, Long userId);
}
