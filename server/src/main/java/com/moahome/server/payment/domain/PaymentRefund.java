package com.moahome.server.payment.domain;

import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import com.moahome.server.banking.domain.BankTransaction;
import com.moahome.server.payment.exception.PaymentException;

@Getter
@Entity
@Table(name = "payment_refunds")
public class PaymentRefund {
	@Id
	private UUID id;

	@Column(name = "property_id", nullable = false)
	private UUID propertyId;

	@Column(name = "payment_id", nullable = false)
	private UUID paymentId;

	@Column(name = "unit_id", nullable = false)
	private UUID unitId;

	@Column(name = "building_id")
	private UUID buildingId;

	@Column(name = "bank_transaction_id", nullable = false)
	private UUID bankTransactionId;

	@Column(name = "bank_account_id", nullable = false)
	private UUID bankAccountId;

	@Column(name = "refund_date", nullable = false)
	private LocalDate refundDate;

	@Column(nullable = false, precision = 15, scale = 0)
	private BigDecimal amount;

	@Column(nullable = false, length = 20)
	private String status;

	@Column(name = "created_by", nullable = false)
	private UUID createdBy;

	@Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime createdAt;

	@Column(name = "canceled_by")
	private UUID canceledBy;

	@Column(name = "canceled_at", columnDefinition = "timestamptz")
	private OffsetDateTime canceledAt;

	protected PaymentRefund() { }

	/** 실제 출금 전액을 원입금에 연결하고 세대·보유금 귀속 동을 스냅샷으로 보존합니다. */
	public static PaymentRefund create(UUID id, Payment payment, BankTransaction outgoing, UUID actor, OffsetDateTime at) {
		if (!payment.getPropertyId().equals(outgoing.getPropertyId()) || payment.getDeletedAt() != null
			|| !"CONFIRMED".equals(payment.getStatus()) || !"HOUSEHOLD".equals(payment.getReceiptType())
			|| payment.getMatchedUnitId() == null || outgoing.getDeletedAt() != null
			|| !"EXPENSE".equals(outgoing.getDirection()) || outgoing.isTransferCandidate()
			|| outgoing.getAmount().signum() <= 0 || outgoing.getTransactionDate().isBefore(payment.getPaymentDate()))
			throw new PaymentException("PAYMENT_REFUND_CONFLICT");
		PaymentRefund r = new PaymentRefund();
		r.id = id;
		r.propertyId = payment.getPropertyId();
		r.paymentId = payment.getId();
		r.unitId = payment.getMatchedUnitId();
		r.buildingId = payment.getCashBuildingId();
		r.bankTransactionId = outgoing.getId();
		r.bankAccountId = outgoing.getBankAccountId();
		r.refundDate = outgoing.getTransactionDate();
		r.amount = outgoing.getAmount();
		r.status = "ACTIVE";
		r.createdBy = actor;
		r.createdAt = at;
		return r;
	}

	/** 취소도 원입금·출금 및 최초 처리 이력을 보존하며 같은 취소의 재시도는 무해합니다. */
	public void cancel(UUID actor, OffsetDateTime at) {
		if ("CANCELED".equals(status))
			return;
		status = "CANCELED";
		canceledBy = actor;
		canceledAt = at;
	}
}
