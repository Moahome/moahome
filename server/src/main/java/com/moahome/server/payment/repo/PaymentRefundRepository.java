package com.moahome.server.payment.repo;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
import com.moahome.server.payment.domain.PaymentRefund;

public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, UUID> {
	List<PaymentRefund> findByPropertyIdAndStatus(UUID propertyId, String status);
}
