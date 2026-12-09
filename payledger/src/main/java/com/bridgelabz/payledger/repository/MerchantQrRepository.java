package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.MerchantQr;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Persistence operations for {@code payledger.merchant_qr}.
 */
public interface MerchantQrRepository extends JpaRepository<MerchantQr, Long> {

    List<MerchantQr> findByMerchantIdInAndActiveTrue(Collection<Long> merchantIds);
}
