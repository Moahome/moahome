package com.moahome.server.payment.dto;

import java.time.LocalDate;
import java.util.UUID;
import com.moahome.server.payment.domain.PaymentRefund;

public final class PaymentRefundResponse {
	private PaymentRefundResponse() { }
	public record Candidate(UUID paymentId, UUID unitId, String label, String payer, LocalDate date,
		String amount, String available, String refunded) { }
	public record Match(UUID propertyId, String status, Candidate candidate) { }
	public record Saved(UUID id, UUID paymentId, UUID unitId, UUID buildingId, UUID bankTransactionId,
		UUID accountId, LocalDate date, String amount, String status) { }
	public static Saved from(PaymentRefund r) {
		return new Saved(r.getId(), r.getPaymentId(), r.getUnitId(), r.getBuildingId(), r.getBankTransactionId(),
			r.getBankAccountId(), r.getRefundDate(), r.getAmount().toPlainString(), r.getStatus());
	}
}
