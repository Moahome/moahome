package com.moahome.server.payment.service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.moahome.server.payment.domain.*;
import com.moahome.server.payment.repo.*;
import com.moahome.server.payment.dto.*;
import com.moahome.server.payment.exception.PaymentException;
import com.moahome.server.banking.domain.BankTransaction;
import com.moahome.server.banking.repo.*;
import com.moahome.server.billing.domain.BillingCalendar;
import com.moahome.server.expense.repo.ExpenseRepository;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.common.security.PaymentTextSecurity;

@Service
@Transactional(readOnly = true)
public class PaymentRefundService {
	private final PaymentRefundRepository refunds;
	private final PaymentRepository payments;
	private final PaymentAllocationRepository allocations;
	private final BankTransactionRepository transactions;
	private final ExpenseRepository expenses;
	private final BankTransferRepository transfers;
	private final BankTransferPostingRepository postings;
	private final PropertyRepository properties;
	private final UnitRepository units;
	private final BuildingRepository buildings;
	private final ManagementAccessService access;
	private final PaymentTextSecurity security;
	private final CumulativePaymentService cumulative;
	private final Clock clock;

	public PaymentRefundService(PaymentRefundRepository refunds, PaymentRepository payments,
		PaymentAllocationRepository allocations, BankTransactionRepository transactions, ExpenseRepository expenses,
		BankTransferRepository transfers, BankTransferPostingRepository postings, PropertyRepository properties,
		UnitRepository units, BuildingRepository buildings, ManagementAccessService access,
		@Lazy PaymentTextSecurity security, CumulativePaymentService cumulative, Clock clock) {
		this.refunds = refunds;
		this.payments = payments;
		this.allocations = allocations;
		this.transactions = transactions;
		this.expenses = expenses;
		this.transfers = transfers;
		this.postings = postings;
		this.properties = properties;
		this.units = units;
		this.buildings = buildings;
		this.access = access;
		this.security = security;
		this.cumulative = cumulative;
		this.clock = clock;
	}

	/** 세대의 납부 상태와 무관하게 확정 입금을 조회하고 원입금에서 이미 환급한 금액만 제외합니다. */
	public List<PaymentRefundResponse.Candidate> candidates(UUID actor, UUID property, LocalDate date) {
		access.getManagementContext(actor, property);
		if (date == null || date.isAfter(LocalDate.now(clock.withZone(BillingCalendar.ZONE))))
			throw new PaymentException("INVALID_PAYMENT_DATE");
		Map<UUID, BigDecimal> returned = returned(property);
		Map<UUID, String> buildingNames = buildings.findByPropertyId(property).stream()
			.collect(Collectors.toMap(b -> b.getId(), b -> b.getName()));
		Map<UUID, String> labels = units.findByPropertyId(property).stream().collect(Collectors.toMap(u -> u.getId(),
			u -> buildingNames.getOrDefault(u.getBuildingId(), "") + " " + u.getUnitNumber() + "호"));
		return payments.findByPropertyIdOrderByPaymentDateDescCreatedAtDesc(property).stream()
			.filter(p -> p.getDeletedAt() == null && "CONFIRMED".equals(p.getStatus())
				&& "HOUSEHOLD".equals(p.getReceiptType()) && p.getMatchedUnitId() != null && !p.getPaymentDate().isAfter(date))
			.map(p -> new PaymentRefundResponse.Candidate(p.getId(), p.getMatchedUnitId(), labels.getOrDefault(p.getMatchedUnitId(), "세대"),
				security.decrypt(p.getPayerNameEncrypted()), p.getPaymentDate(), p.getAmount().toPlainString(),
				p.getAmount().subtract(returned.getOrDefault(p.getId(), BigDecimal.ZERO)).toPlainString(),
				returned.getOrDefault(p.getId(), BigDecimal.ZERO).toPlainString()))
			.filter(c -> new BigDecimal(c.available()).signum() > 0).toList();
	}

	/** 이름·반환 가능액의 완전 일치 한 건만 제안하며 다른 세대의 동명이인과 여러 원입금은 추정하지 않습니다. */
	public PaymentRefundResponse.Match match(UUID actor, UUID property, PaymentRefundRequests.Match request) {
		access.getManagementContext(actor, property);
		BigDecimal amount = new BigDecimal(request.amount());
		if (amount.signum() <= 0)
			throw new PaymentException("INVALID_AMOUNT");
		List<PaymentRefundResponse.Candidate> available = candidates(actor, property, request.date());
		String nameHash = security.nameHash(request.payer());
		// 과거 다른 세대에도 같은 이름으로 확정한 이력이 있으면 잔액이 한 곳에만 남아도 자동 추정하지 않습니다.
		Set<UUID> namedUnits = payments.findByPropertyIdOrderByPaymentDateDescCreatedAtDesc(property).stream()
			.filter(p -> p.getDeletedAt() == null && "CONFIRMED".equals(p.getStatus())
				&& "HOUSEHOLD".equals(p.getReceiptType()) && p.getMatchedUnitId() != null
				&& !p.getPaymentDate().isAfter(request.date()) && nameHash.equals(p.getPayerNameHmac()))
			.map(Payment::getMatchedUnitId).collect(Collectors.toSet());
		if (namedUnits.size() > 1)
			return new PaymentRefundResponse.Match(property, "AMBIGUOUS", null);
		List<PaymentRefundResponse.Candidate> named = available.stream()
			.filter(c -> nameHash.equals(security.nameHash(c.payer()))).toList();
		if (named.isEmpty())
			return new PaymentRefundResponse.Match(property, "NO_MATCH", null);
		List<PaymentRefundResponse.Candidate> exact = named.stream()
			.filter(c -> amount.compareTo(new BigDecimal(c.available())) == 0).toList();
		if (exact.isEmpty())
			return new PaymentRefundResponse.Match(property, "AMOUNT_MISMATCH", null);
		if (exact.size() != 1)
			return new PaymentRefundResponse.Match(property, "AMBIGUOUS", null);
		return new PaymentRefundResponse.Match(property, "MATCHED", exact.getFirst());
	}

	/** 자동 확정도 환급 분류 요청을 받은 때만 수행하며 실제 은행 원본으로 잠금 아래 재매칭합니다. */
	@Transactional
	public PaymentRefundResponse.Saved confirmAutomatic(UUID actor, UUID property, PaymentRefundRequests.Create request) {
		return confirm(actor, property, request, true);
	}

	/** 관리대상 잠금으로 충당·다른 환급과 직렬화하고 같은 요청 UUID의 응답 유실 재시도를 복원합니다. */
	@Transactional
	public PaymentRefundResponse.Saved confirm(UUID actor, UUID property, PaymentRefundRequests.Create request) {
		return confirm(actor, property, request, false);
	}

	private PaymentRefundResponse.Saved confirm(UUID actor, UUID property, PaymentRefundRequests.Create request,
		boolean automatic) {
		lock(actor, property);
		Optional<PaymentRefund> existing = refunds.findById(request.id());
		if (existing.isPresent()) {
			PaymentRefund r = existing.get();
			if (!r.getPropertyId().equals(property) || !r.getPaymentId().equals(request.paymentId())
				|| !r.getBankTransactionId().equals(request.transactionId()))
				throw new PaymentException("PAYMENT_REQUEST_CONFLICT");
			return PaymentRefundResponse.from(r);
		}
		Payment payment = payments.findById(request.paymentId()).filter(p -> property.equals(p.getPropertyId()))
			.orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND"));
		BankTransaction outgoing = transactions.findById(request.transactionId()).filter(t -> property.equals(t.getPropertyId()))
			.orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND"));
		var target = properties.findById(property).orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND"));
		if (target.getBalanceCutoffDate() != null && !outgoing.getTransactionDate().isAfter(target.getBalanceCutoffDate()))
			throw new PaymentException("PAYMENT_BEFORE_OPENING_CUTOFF");
		LocalDate today = LocalDate.now(clock.withZone(BillingCalendar.ZONE));
		if (outgoing.getTransactionDate().isAfter(today) || expenses.findByBankTransactionId(outgoing.getId()).isPresent()
			|| refunds.findByPropertyIdAndStatus(property, "ACTIVE").stream().anyMatch(r -> outgoing.getId().equals(r.getBankTransactionId()))
			|| transfers.findByPropertyId(property).stream().anyMatch(t -> t.getCanceledAt() == null
				&& (outgoing.getId().equals(t.getOutgoingId()) || outgoing.getId().equals(t.getIncomingId())))
			|| postings.findByPropertyId(property).stream().anyMatch(t -> outgoing.getId().equals(t.getSourceTransactionId())
				|| outgoing.getId().equals(t.getCounterpartTransactionId())))
			throw new PaymentException("PAYMENT_REFUND_CONFLICT");
		// 같은 잠금 안에서 현재 충당을 확인하고, 이미 납부한 입금도 환급 후 남은 금액으로 다시 충당합니다.
		cumulative.settle(property, actor);
		if (automatic) {
			// 브라우저가 보낸 이름·금액은 확정 근거로 쓰지 않습니다. 현재 실제 출금과 이미 환급한 금액을 제외한 원입금을 대조합니다.
			PaymentRefundResponse.Match current = match(actor, property, new PaymentRefundRequests.Match(
				outgoing.getTransactionDate(), outgoing.getAmount().toPlainString(), security.decrypt(outgoing.getPayerNameEncrypted())));
			if (!"MATCHED".equals(current.status()) || !payment.getId().equals(current.candidate().paymentId()))
				throw new PaymentException("PAYMENT_REFUND_MATCH_CHANGED");
		}
		BigDecimal available = payment.getAmount()
			.subtract(returned(property).getOrDefault(payment.getId(), BigDecimal.ZERO));
		if (outgoing.getAmount().compareTo(available) > 0)
			throw new PaymentException("PAYMENT_REFUND_EXCEEDS_AVAILABLE");
		PaymentRefund refund = PaymentRefund.create(request.id(), payment, outgoing, actor, OffsetDateTime.now(clock));
		refunds.saveAndFlush(refund);
		// 지연 예산 제약은 커밋 시 검사하므로 환급과 기존 충당 축소를 같은 트랜잭션에서 확정합니다.
		if (used(property).getOrDefault(payment.getId(), BigDecimal.ZERO)
			.compareTo(available.subtract(outgoing.getAmount())) > 0)
			cumulative.reallocateAfterRefund(property, payment.getId(), actor);
		return PaymentRefundResponse.from(refund);
	}

	/** 분류 취소는 실제 은행 출금을 삭제하지 않고 반환 가능액을 복구한 뒤 미납에 다시 충당합니다. */
	@Transactional
	public PaymentRefundResponse.Saved cancel(UUID actor, UUID property, UUID id) {
		lock(actor, property);
		PaymentRefund refund = refunds.findById(id).filter(r -> property.equals(r.getPropertyId()))
			.orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND"));
		refund.cancel(actor, OffsetDateTime.now(clock));
		refunds.flush();
		cumulative.settle(property, actor);
		return PaymentRefundResponse.from(refund);
	}

	private void lock(UUID actor, UUID property) {
		access.getManagementContext(actor, property);
		var target = properties.findForUnitUpdate(property).orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND"));
		access.getManagementContext(actor, property);
		if (target.getManagementStartedAt() == null)
			throw new PaymentException("OPENING_BALANCE_REQUIRED");
	}

	private Map<UUID, BigDecimal> used(UUID property) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		allocations.findByPropertyId(property).stream().filter(a -> "ACTIVE".equals(a.getStatus()))
			.forEach(a -> result.merge(a.getPaymentId(), a.getAllocatedAmount(), BigDecimal::add));
		return result;
	}

	private Map<UUID, BigDecimal> returned(UUID property) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		refunds.findByPropertyIdAndStatus(property, "ACTIVE")
			.forEach(r -> result.merge(r.getPaymentId(), r.getAmount(), BigDecimal::add));
		return result;
	}
}
