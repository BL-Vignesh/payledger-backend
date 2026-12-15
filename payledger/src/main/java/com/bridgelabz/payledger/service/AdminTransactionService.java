package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.AdminTransactionResponse;
import com.bridgelabz.payledger.repository.AdminTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminTransactionService {

    private final AdminTransactionRepository adminTransactionRepository;

    public AdminTransactionService(
            AdminTransactionRepository adminTransactionRepository) {
        this.adminTransactionRepository = adminTransactionRepository;
    }

    @Transactional(readOnly = true)
    public List<AdminTransactionResponse> getAllTransactions() {

        List<Object[]> results = adminTransactionRepository.findAllAdminTransactions();
        List<AdminTransactionResponse> transactions = new ArrayList<>();
        Instant date;
        for (Object[] row : results) {
            if (row[0] instanceof Timestamp timestamp) {
                date = timestamp.toInstant();
            } else {
                date = (Instant) row[0];
            }
            transactions.add(new AdminTransactionResponse(
                    date,
                    (String) row[1],
                    (String) row[2],
                    (String) row[3],
                    (String) row[4],
                    ((Number) row[5]).longValue(),
                    (String) row[6],
                    (String) row[7]
            ));
        }
        return transactions;
    }
}