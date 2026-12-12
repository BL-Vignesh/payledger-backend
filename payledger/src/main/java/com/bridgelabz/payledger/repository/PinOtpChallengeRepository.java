package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.PinOtpChallenge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for {@code payledger.pin_otp_challenge}.
 */
public interface PinOtpChallengeRepository extends JpaRepository<PinOtpChallenge, Long> {

    Optional<PinOtpChallenge> findTopByUserIdAndPurposeAndConsumedAtIsNullOrderByIdDesc(Long userId, String purpose);

    List<PinOtpChallenge> findByUserIdAndPurposeAndConsumedAtIsNull(Long userId, String purpose);
}
