package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.dto.ProfileKycDtos.ContactVerificationResponse;
import com.bridgelabz.payledger.dto.ProfileKycDtos.OpsKycQueueItemResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcProfileKycRepository implements ProfileKycRepository {

    private final JdbcClient jdbcClient;

    public JdbcProfileKycRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<KycSubmissionRow> findLatestKycByUserId(Long userId) {
        return jdbcClient.sql("""
                        SELECT ks.id,
                               ks.status,
                               MAX(CASE WHEN kd.doc_type = 'AADHAAR' THEN kd.masked_number END) AS masked_aadhaar,
                               MAX(CASE WHEN kd.doc_type = 'PAN' THEN kd.masked_number END) AS masked_pan,
                               ks.submitted_at,
                               ks.decided_at,
                               su.name AS decided_by_name,
                               ks.decision_reason
                          FROM payledger.kyc_submission ks
                          LEFT JOIN payledger.kyc_document kd ON kd.submission_id = ks.id
                          LEFT JOIN payledger.staff_user su ON su.id = ks.checker_id
                         WHERE ks.user_id = :userId
                         GROUP BY ks.id, ks.status, ks.submitted_at, ks.decided_at, su.name, ks.decision_reason
                         ORDER BY ks.submitted_at DESC, ks.id DESC
                         LIMIT 1
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> {
                    OffsetDateTime submitted = rs.getObject("submitted_at", OffsetDateTime.class);
                    OffsetDateTime decided = rs.getObject("decided_at", OffsetDateTime.class);
                    return new KycSubmissionRow(
                            rs.getLong("id"),
                            rs.getString("status"),
                            rs.getString("masked_aadhaar"),
                            rs.getString("masked_pan"),
                            submitted != null ? submitted.toInstant().toString() : null,
                            decided != null ? decided.toInstant().toString() : null,
                            rs.getString("decided_by_name"),
                            rs.getString("decision_reason")
                    );
                })
                .optional();
    }

    @Override
    public long upsertKycSubmission(
            Long userId,
            String maskedAadhaar,
            String aadhaarChecksum,
            String maskedPan,
            String panChecksum) {
        Optional<Long> openSubmissionId = jdbcClient.sql("""
                        SELECT id
                          FROM payledger.kyc_submission
                         WHERE user_id = :userId
                           AND status IN ('SUBMITTED', 'RECOMMENDED')
                         ORDER BY id DESC
                         LIMIT 1
                        """)
                .param("userId", userId)
                .query(Long.class)
                .optional();

        long submissionId = openSubmissionId.orElseGet(() -> jdbcClient.sql("""
                        INSERT INTO payledger.kyc_submission (user_id, status)
                        VALUES (:userId, 'SUBMITTED')
                        RETURNING id
                        """)
                .param("userId", userId)
                .query(Long.class)
                .single());

        upsertKycDocument(submissionId, "AADHAAR", maskedAadhaar, aadhaarChecksum);
        upsertKycDocument(submissionId, "PAN", maskedPan, panChecksum);
        return submissionId;
    }

    @Override
    public boolean existsDocumentChecksumForOtherUser(Long userId, String docType, String checksumSha256) {
        Integer count = jdbcClient.sql("""
                        SELECT COUNT(*)
                          FROM payledger.kyc_document kd
                          JOIN payledger.kyc_submission ks ON ks.id = kd.submission_id
                         WHERE kd.doc_type = :docType
                           AND kd.checksum_sha256 = :checksum
                           AND ks.user_id <> :userId
                           AND ks.status <> 'REJECTED'
                        """)
                .param("docType", docType)
                .param("checksum", checksumSha256)
                .param("userId", userId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public void autoRecommendSubmission(long submissionId, String makerNote) {
        long makerId = ensureStaffUser("kyc-maker@payledger.in", "Auto KYC Verifier", "OPS_AGENT");
        jdbcClient.sql("""
                        UPDATE payledger.kyc_submission
                           SET status = 'RECOMMENDED',
                               maker_id = :makerId,
                               maker_recommendation = 'APPROVE',
                               maker_note = :makerNote,
                               recommended_at = now(),
                               checker_id = NULL,
                               decided_at = NULL
                         WHERE id = :submissionId
                        """)
                .param("makerId", makerId)
                .param("makerNote", makerNote)
                .param("submissionId", submissionId)
                .update();
    }

    private void upsertKycDocument(long submissionId, String docType, String maskedNumber, String checksumSha256) {
        jdbcClient.sql("""
                        INSERT INTO payledger.kyc_document
                            (submission_id, doc_type, masked_number, storage_key, checksum_sha256, size_bytes)
                        VALUES
                            (:submissionId, :docType, :maskedNumber, :storageKey, :checksum, 1024)
                        ON CONFLICT (submission_id, doc_type) DO UPDATE
                           SET masked_number = EXCLUDED.masked_number,
                               checksum_sha256 = EXCLUDED.checksum_sha256,
                               uploaded_at = now()
                        """)
                .param("submissionId", submissionId)
                .param("docType", docType)
                .param("maskedNumber", maskedNumber)
                .param("storageKey", "kyc/" + submissionId + "/" + docType.toLowerCase())
                .param("checksum", checksumSha256)
                .update();
    }

    @Override
    public void updateUserKycStatusAndTier(Long userId, String kycStatus, String tierCode) {
        if (tierCode != null) {
            jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET kyc_status = :kycStatus,
                                   tier_code = :tierCode
                             WHERE id = :userId
                            """)
                    .param("kycStatus", kycStatus)
                    .param("tierCode", tierCode)
                    .param("userId", userId)
                    .update();
        } else {
            jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET kyc_status = :kycStatus
                             WHERE id = :userId
                            """)
                    .param("kycStatus", kycStatus)
                    .param("userId", userId)
                    .update();
        }
    }

    @Override
    public ContactVerificationResponse findContactVerification(Long userId) {
        return jdbcClient.sql("""
                        SELECT mobile_verified,
                               email_verified,
                               mobile_verified_at,
                               email_verified_at,
                               mobile_change_count,
                               email_change_count
                          FROM payledger.app_user
                         WHERE id = :userId
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> {
                    OffsetDateTime mobileAt = rs.getObject("mobile_verified_at", OffsetDateTime.class);
                    OffsetDateTime emailAt = rs.getObject("email_verified_at", OffsetDateTime.class);
                    int mobileUsed = rs.getInt("mobile_change_count");
                    int emailUsed = rs.getInt("email_change_count");
                    int maxChanges = 3;
                    return new ContactVerificationResponse(
                            rs.getBoolean("mobile_verified"),
                            rs.getBoolean("email_verified"),
                            mobileAt != null ? mobileAt.toInstant().toString() : null,
                            emailAt != null ? emailAt.toInstant().toString() : null,
                            mobileUsed,
                            Math.max(0, maxChanges - mobileUsed),
                            emailUsed,
                            Math.max(0, maxChanges - emailUsed),
                            maxChanges
                    );
                })
                .single();
    }

    @Override
    public void createContactOtpChallenge(Long userId, String channel, String target, String otpHash, Instant expiresAt) {
        jdbcClient.sql("""
                        INSERT INTO payledger.contact_otp_challenge
                            (user_id, channel, target, otp_hash, expires_at)
                        VALUES
                            (:userId, :channel, :target, :otpHash, :expiresAt)
                        """)
                .param("userId", userId)
                .param("channel", channel)
                .param("target", target)
                .param("otpHash", otpHash)
                .param("expiresAt", OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC))
                .update();
    }

    @Override
    public Optional<OtpChallengeRow> findLatestActiveOtp(Long userId, String channel) {
        return jdbcClient.sql("""
                        SELECT id, otp_hash, expires_at
                          FROM payledger.contact_otp_challenge
                         WHERE user_id = :userId
                           AND channel = :channel
                           AND consumed_at IS NULL
                         ORDER BY id DESC
                         LIMIT 1
                        """)
                .param("userId", userId)
                .param("channel", channel)
                .query((rs, rowNum) -> new OtpChallengeRow(
                        rs.getLong("id"),
                        rs.getString("otp_hash"),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant()
                ))
                .optional();
    }

    @Override
    public void markOtpConsumed(long challengeId) {
        jdbcClient.sql("""
                        UPDATE payledger.contact_otp_challenge
                           SET consumed_at = now()
                         WHERE id = :challengeId
                        """)
                .param("challengeId", challengeId)
                .update();
    }

    @Override
    public void markContactVerified(Long userId, String channel) {
        if ("MOBILE".equals(channel)) {
            jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET mobile_verified = true,
                                   mobile_verified_at = now()
                             WHERE id = :userId
                            """)
                    .param("userId", userId)
                    .update();
        } else {
            jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET email_verified = true,
                                   email_verified_at = now()
                             WHERE id = :userId
                            """)
                    .param("userId", userId)
                    .update();
        }
    }

    @Override
    public int getContactChangeCount(Long userId, String channel) {
        String column = "MOBILE".equals(channel) ? "mobile_change_count" : "email_change_count";
        Integer count = jdbcClient.sql("SELECT " + column + " FROM payledger.app_user WHERE id = :userId")
                .param("userId", userId)
                .query(Integer.class)
                .single();
        return count != null ? count : 0;
    }

    @Override
    public boolean existsContactForOtherUser(Long userId, String channel, String value) {
        String sql = "MOBILE".equals(channel)
                ? "SELECT COUNT(*) FROM payledger.app_user WHERE mobile = :value AND id <> :userId"
                : "SELECT COUNT(*) FROM payledger.app_user WHERE LOWER(email) = LOWER(:value) AND id <> :userId";
        Integer count = jdbcClient.sql(sql)
                .param("value", value)
                .param("userId", userId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public Optional<OtpChallengeRow> findLatestActiveOtpForTarget(Long userId, String channel, String target) {
        return jdbcClient.sql("""
                        SELECT id, otp_hash, expires_at
                          FROM payledger.contact_otp_challenge
                         WHERE user_id = :userId
                           AND channel = :channel
                           AND target = :target
                           AND consumed_at IS NULL
                         ORDER BY id DESC
                         LIMIT 1
                        """)
                .param("userId", userId)
                .param("channel", channel)
                .param("target", target)
                .query((rs, rowNum) -> new OtpChallengeRow(
                        rs.getLong("id"),
                        rs.getString("otp_hash"),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant()
                ))
                .optional();
    }

    @Override
    public boolean updateContactAndMarkVerified(Long userId, String channel, String newValue, int maxChanges) {
        int updated;
        if ("MOBILE".equals(channel)) {
            updated = jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET mobile = :newValue,
                                   mobile_verified = true,
                                   mobile_verified_at = now(),
                                   mobile_change_count = mobile_change_count + 1
                             WHERE id = :userId
                               AND mobile_change_count < :maxChanges
                            """)
                    .param("newValue", newValue)
                    .param("userId", userId)
                    .param("maxChanges", maxChanges)
                    .update();
        } else {
            updated = jdbcClient.sql("""
                            UPDATE payledger.app_user
                               SET email = :newValue,
                                   email_verified = true,
                                   email_verified_at = now(),
                                   email_change_count = email_change_count + 1
                             WHERE id = :userId
                               AND email_change_count < :maxChanges
                            """)
                    .param("newValue", newValue)
                    .param("userId", userId)
                    .param("maxChanges", maxChanges)
                    .update();
        }
        return updated > 0;
    }

    @Override
    public List<OpsKycQueueItemResponse> findOpsKycQueue() {
        return jdbcClient.sql("""
                        SELECT ks.id::text AS id,
                               ks.user_id::text AS user_id,
                               au.name AS customer_name,
                               au.mobile,
                               MAX(CASE WHEN kd.doc_type = 'AADHAAR' THEN kd.masked_number END) AS masked_aadhaar,
                               MAX(CASE WHEN kd.doc_type = 'PAN' THEN kd.masked_number END) AS masked_pan,
                               ks.status,
                               ks.submitted_at,
                               ks.decided_at,
                               su.name AS decided_by_name,
                               ks.decision_reason
                          FROM payledger.kyc_submission ks
                          JOIN payledger.app_user au ON au.id = ks.user_id
                          LEFT JOIN payledger.kyc_document kd ON kd.submission_id = ks.id
                          LEFT JOIN payledger.staff_user su ON su.id = ks.checker_id
                         GROUP BY ks.id, ks.user_id, au.name, au.mobile, ks.status, ks.submitted_at, ks.decided_at, su.name, ks.decision_reason
                         ORDER BY ks.submitted_at DESC, ks.id DESC
                        """)
                .query((rs, rowNum) -> {
                    String mobile = rs.getString("mobile");
                    String maskedMobile = (mobile != null && mobile.length() >= 5)
                            ? mobile.substring(0, 2) + "•••••" + mobile.substring(mobile.length() - 3)
                            : "98•••••000";
                    String rawStatus = rs.getString("status");
                    String uiStatus = switch (rawStatus) {
                        case "APPROVED" -> "Approved";
                        case "REJECTED" -> "Rejected";
                        default -> "Pending";
                    };
                    OffsetDateTime submitted = rs.getObject("submitted_at", OffsetDateTime.class);
                    OffsetDateTime decided = rs.getObject("decided_at", OffsetDateTime.class);
                    return new OpsKycQueueItemResponse(
                            rs.getString("id"),
                            rs.getString("user_id"),
                            rs.getString("customer_name"),
                            maskedMobile,
                            rs.getString("masked_aadhaar"),
                            rs.getString("masked_pan"),
                            uiStatus,
                            submitted != null ? submitted.toInstant().toString() : null,
                            decided != null ? decided.toInstant().toString() : null,
                            rs.getString("decided_by_name"),
                            rs.getString("decision_reason")
                    );
                })
                .list();
    }

    @Override
    public Optional<Long> decideKycSubmission(long submissionId, String status, String staffName, String decisionNote) {
        long makerId = ensureStaffUser("kyc-maker@payledger.in", "KYC Maker", "OPS_AGENT");
        long checkerId = ensureStaffUser("kyc-checker@payledger.in",
                (staffName != null && !staffName.isBlank()) ? staffName : "KYC Supervisor",
                "OPS_SUPERVISOR");
        String recommendation = "APPROVED".equals(status) ? "APPROVE" : "REJECT";

        return jdbcClient.sql("""
                        UPDATE payledger.kyc_submission
                           SET status = :status,
                               maker_id = COALESCE(maker_id, :makerId),
                               maker_recommendation = COALESCE(maker_recommendation, :recommendation),
                               recommended_at = COALESCE(recommended_at, now()),
                               checker_id = :checkerId,
                               decision_reason = :decisionReason,
                               decided_at = now()
                         WHERE id = :submissionId
                         RETURNING user_id
                        """)
                .param("status", status)
                .param("makerId", makerId)
                .param("recommendation", recommendation)
                .param("checkerId", checkerId)
                .param("decisionReason", decisionNote)
                .param("submissionId", submissionId)
                .query(Long.class)
                .optional();
    }

    private long ensureStaffUser(String email, String name, String role) {
        Optional<Long> existing = jdbcClient.sql("""
                        SELECT id FROM payledger.staff_user WHERE email = :email
                        """)
                .param("email", email)
                .query(Long.class)
                .optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        return jdbcClient.sql("""
                        INSERT INTO payledger.staff_user (keycloak_id, name, email, role)
                        VALUES (:keycloakId, :name, :email, :role)
                        RETURNING id
                        """)
                .param("keycloakId", UUID.randomUUID())
                .param("name", name)
                .param("email", email)
                .param("role", role)
                .query(Long.class)
                .single();
    }
}
