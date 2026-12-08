package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.SagaStepLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Persistence operations for {@code payledger.saga_step_log}.
 */
public interface SagaStepLogRepository extends JpaRepository<SagaStepLog, Long> {

    List<SagaStepLog> findByTransferIdOrderByIdAsc(Long transferId);

    List<SagaStepLog> findByTransferIdInOrderByIdAsc(Collection<Long> transferIds);
}
