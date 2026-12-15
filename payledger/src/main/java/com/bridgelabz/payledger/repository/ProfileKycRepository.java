package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ProfileKycRepository {

    Optional<KycSubmissionRow> findLatestKycByUserId(Long userId);

    long upsertKycSubmission(
            Long userId,
            String maskedAadhaar,
            String aadhaarChecksum,
            String maskedPan,
            String panChecksum
    );

    boolean existsDocumentChecksumForOtherUser(Long userId, String docType, String checksumSha256);

    void autoRecommendSubmission(long submissionId, String makerNote);

    void updateUserKycStatusAndTier(Long userId, String kycStatus, String tierCode);

    ContactVerificationResponse findContactVerification(Long userId);

    void createContactOtpChallenge(Long userId, String channel, String target, String otpHash, Instant expiresAt);

    Optional<OtpChallengeRow> findLatestActiveOtp(Long userId, String channel);

    void markOtpConsumed(long challengeId);

    void markContactVerified(Long userId, String channel);

    int getContactChangeCount(Long userId, String channel);

    boolean existsContactForOtherUser(Long userId, String channel, String value);

    Optional<OtpChallengeRow> findLatestActiveOtpForTarget(Long userId, String channel, String target);

    boolean updateContactAndMarkVerified(Long userId, String channel, String newValue, int maxChanges);

    List<OpsKycQueueItemResponse> findOpsKycQueue();

    Optional<Long> decideKycSubmission(long submissionId, String status, String staffName, String decisionNote);

    record KycSubmissionRow(
            long id,
            String status,
            String maskedAadhaar,
            String maskedPan,
            String submittedAt,
            String decidedAt,
            String decidedByName,
            String decisionReason
    ) {
    }

    record OtpChallengeRow(
            long id,
            String otpHash,
            Instant expiresAt
    ) {
    }
}
