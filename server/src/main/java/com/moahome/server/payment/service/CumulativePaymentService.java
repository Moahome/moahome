package com.moahome.server.payment.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.moahome.server.billing.domain.BillingPeriod;
import com.moahome.server.billing.domain.Charge;
import com.moahome.server.billing.domain.CreditApplication;
import com.moahome.server.billing.domain.OpeningBalanceBatch;
import com.moahome.server.billing.repo.BillingPeriodRepository;
import com.moahome.server.billing.repo.ChargeRepository;
import com.moahome.server.billing.repo.CreditApplicationRepository;
import com.moahome.server.billing.repo.OpeningBalanceBatchRepository;
import com.moahome.server.billing.repo.OpeningBalanceItemRepository;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.payment.domain.*;
import com.moahome.server.payment.repo.*;

@Service
public class CumulativePaymentService {
	private final PaymentRefundRepository refunds;

	private final PaymentRepository payments;

	private final PaymentAllocationRepository allocations;

	private final PaymentEventRepository events;

	private final ChargeRepository charges;

	private final BillingPeriodRepository periods;

	private final PaymentTextSecurity security;

	private final Clock clock;

	private final OpeningBalanceBatchRepository openingBatches;

	private final OpeningBalanceItemRepository openingItems;

	private final CreditApplicationRepository creditApplications;

	public CumulativePaymentService(PaymentRepository payments, PaymentAllocationRepository allocations,
	    PaymentEventRepository events, ChargeRepository charges, BillingPeriodRepository periods,
	    @Lazy PaymentTextSecurity security, Clock clock,
	    OpeningBalanceBatchRepository openingBatches,
	    OpeningBalanceItemRepository openingItems,
	    CreditApplicationRepository creditApplications, PaymentRefundRepository refunds) {

		this.refunds = refunds;
		this.payments = payments;
		this.allocations = allocations;
		this.events = events;
		this.charges = charges;
		this.periods = periods;
		this.security = security;
		this.clock = clock;
		this.openingBatches = openingBatches;
		this.openingItems = openingItems;
		this.creditApplications = creditApplications;
	}

	/** 환급으로 원입금 예산이 줄면 기존 충당 이력을 취소로 보존하고 잔액을 기존 청구 순서로 재충당합니다.
	 * 호출자는 관리대상 잠금을 보유해야 하며 환급·충당·감사는 하나의 트랜잭션으로 함께 롤백됩니다. */
	@Transactional
	public void reallocateAfterRefund(UUID property, UUID paymentId, UUID actor) {
		OffsetDateTime at = OffsetDateTime.now(clock);
		Payment payment = payments.findById(paymentId)
			.filter(p -> property.equals(p.getPropertyId())).orElseThrow();
		for (PaymentAllocation allocation : allocations.findByPropertyId(property)) {
			if (!paymentId.equals(allocation.getPaymentId()) || !"ACTIVE".equals(allocation.getStatus()))
				continue;
			String detail = "charge=" + allocation.getChargeId() + ",before="
				+ allocation.getAllocatedAmount().toPlainString();
			allocation.cancel(actor, at);
			events.save(PaymentEvent.record(payment, "REFUND_ALLOCATIONS_RESET", security.protect(detail).encrypted(), actor, at));
		}
		// 취소 행을 먼저 반영해야 같은 원입금·청구의 새 ACTIVE 충당과 충돌하지 않습니다.
		allocations.flush();
		events.flush();
		settle(property, actor);
	}

	/** 호출자가 관리대상 잠금을 보유한 같은 트랜잭션에서 누적 입금을 미납 청구에 충당하고 남은 금액은 선입금으로 유지합니다. */
	@Transactional
	public void settle(UUID property, UUID actor) {
		List<Payment> receipts = payments.findByPropertyIdOrderByPaymentDateDescCreatedAtDesc(property).stream()
		    .filter(p -> p.getDeletedAt() == null && "CONFIRMED".equals(p.getStatus())
		        && "HOUSEHOLD".equals(p.getReceiptType()))
		    .sorted(Comparator.comparing((Payment entry) -> entry.getPaymentDate()).thenComparing(entry -> entry.getCreatedAt())
		        .thenComparing(entry -> entry.getId()))
		    .toList();
		Map<UUID, BillingPeriod> issued = periods.findByPropertyIdOrderByBillingYearDescBillingMonthDesc(property)
		    .stream().filter(p -> "ISSUED".equals(p.getStatus())).collect(Collectors.toMap(p -> p.getId(), p -> p));
		Map<UUID, List<Charge>> targets = charges.findByPropertyId(property).stream()
		    .filter(c -> "ISSUED".equals(c.getStatus()) && c.getTotalAmount().signum() > 0
		        && ("OPENING_RECEIVABLE".equals(c.getChargeType()) || issued.containsKey(c.getBillingPeriodId())))
		    .sorted(Comparator.comparing((Charge c) -> "OPENING_RECEIVABLE".equals(c.getChargeType()) ? 0 : 1)
		        .thenComparing(entry -> entry.getDueDate()).thenComparing(entry -> entry.getId()))
		    .collect(Collectors.groupingBy(entry -> entry.getUnitId()));
		List<PaymentAllocation> saved = allocations.findByPropertyId(property).stream()
		    .filter(a -> "ACTIVE".equals(a.getStatus())).toList();
		Map<UUID, BigDecimal> used = new HashMap<>(), paid = new HashMap<>();
		Map<String, PaymentAllocation> pairs = new HashMap<>();
		for (var allocation : saved) {
			used.merge(allocation.getPaymentId(), allocation.getAllocatedAmount(), (bigDecimal, next) -> bigDecimal.add(next));
			paid.merge(allocation.getChargeId(), allocation.getAllocatedAmount(), (bigDecimal, next) -> bigDecimal.add(next));
			pairs.put(allocation.getPaymentId() + ":" + allocation.getChargeId(), allocation);
		}
		var at = OffsetDateTime.now(clock);
		// 기존 선납은 은행 수납을 만들지 않고 별도 충당으로 먼저 반영하며 양쪽 충당 합계가 청구액을 넘지 않게 합니다.
		List<CreditApplication> credits = creditApplications.findByPropertyId(property).stream()
		    .filter(a -> "ACTIVE".equals(a.getStatus())).toList();
		Map<UUID, BigDecimal> creditUsed = new HashMap<>();
		for (var credit : credits) {
			paid.merge(credit.getChargeId(), credit.getAmount(), (bigDecimal, next) -> bigDecimal.add(next));
			creditUsed.merge(credit.getOpeningItemId(), credit.getAmount(), (bigDecimal, next) -> bigDecimal.add(next));
		}
		Map<UUID, OpeningBalanceBatch> confirmed = openingBatches.findByPropertyIdOrderByCreatedAtDesc(property)
		    .stream().filter(b -> "CONFIRMED".equals(b.getStatus())).collect(Collectors.toMap(b -> b.getId(), b -> b));
		for (var source : openingItems.findByPropertyId(property)) {
			var batch = confirmed.get(source.getBatchId());
			if (batch == null)
				continue;
			var remaining = source.getCredit().subtract(creditUsed.getOrDefault(source.getId(), BigDecimal.ZERO));
			for (var charge : targets.getOrDefault(source.getUnitId(), List.of())) {
				if (remaining.signum() <= 0)
					break;
				var balance = charge.getTotalAmount().subtract(paid.getOrDefault(charge.getId(), BigDecimal.ZERO));
				if (balance.signum() <= 0)
					continue;
				var amount = remaining.min(balance);
				var existing = credits.stream()
				    .filter(a -> a.getOpeningItemId().equals(source.getId()) && a.getChargeId().equals(charge.getId()))
				    .findFirst();
				if (existing.isPresent())
					existing.get().increase(amount);
				else
					creditApplications.save(CreditApplication.apply(source, charge,
					    amount, actor == null ? batch.getConfirmedBy() : actor, at));
				paid.merge(charge.getId(), amount, (bigDecimal, next) -> bigDecimal.add(next));
				remaining = remaining.subtract(amount);
			}
		}
		creditApplications.flush();
		// 환급한 금액은 다음 청구가 생성되어도 다시 충당하지 않습니다.
		refunds.findByPropertyIdAndStatus(property, "ACTIVE").forEach(r ->
			used.merge(r.getPaymentId(), r.getAmount(), BigDecimal::add));
		for (var payment : receipts) {
			var left = payment.getAmount().subtract(used.getOrDefault(payment.getId(), BigDecimal.ZERO));
			if (left.signum() <= 0)
				continue;
			// 청구월 순서는 장부 충당을 일관되게 계산하기 위한 기준이며 입금자의 납부 의도를 추정하지 않습니다.
			for (var charge : targets.getOrDefault(payment.getMatchedUnitId(), List.of())) {
				if (left.signum() <= 0)
					break;
				var balance = charge.getTotalAmount().subtract(paid.getOrDefault(charge.getId(), BigDecimal.ZERO));
				if (balance.signum() <= 0)
					continue;
				var amount = left.min(balance);
				var pair = payment.getId() + ":" + charge.getId();
				var allocation = pairs.get(pair);
				var before = allocation == null ? BigDecimal.ZERO : allocation.getAllocatedAmount();
				// 스케줄 충당의 책임자는 원 수납 확정자로 기록하고 별도 자동 충당 이벤트로 수동 확정과 구분합니다.
				UUID responsible = actor == null ? payment.getConfirmedBy() : actor;
				if (allocation == null) {
					allocation = allocations
					    .save(PaymentAllocation.allocate(payment, charge.getId(), amount, responsible, at));
					pairs.put(pair, allocation);
				} else
					allocation.increase(amount);
				String detail = "charge=" + charge.getId() + ",before=" + before.toPlainString() + ",added="
				    + amount.toPlainString();
				events.save(PaymentEvent.record(payment, "CUMULATIVE_APPLIED", security.protect(detail).encrypted(),
				    responsible, at));
				paid.merge(charge.getId(), amount, (bigDecimal, next) -> bigDecimal.add(next));
				left = left.subtract(amount);
			}
		}
		// 미납과 선입금 변경은 수납 확정·취소 또는 청구 생성과 함께 커밋하고 실패하면 모두 롤백합니다.
		allocations.flush();
		events.flush();
	}
}
