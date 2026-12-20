package com.moahome.server.expense.domain;

import java.math.*;
import java.time.*;
import java.util.*;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.moahome.server.expense.exception.ExpenseException;

@Getter
@Entity
@Table(name = "expenses")
public class Expense {
	@Id
	private UUID id;

	@Column(name = "property_id", nullable = false)
	private UUID propertyId;

	@Column(name = "bank_transaction_id")
	private UUID bankTransactionId;

	@Column(name = "canceled_bank_transaction_id")
	private UUID canceledBankTransactionId;

	@Column(name = "replaces_expense_id")
	private UUID replacesExpenseId;

	@Column(name = "source_type", nullable = false, length = 20)
	private String sourceType;

	@Column(name = "bank_account_id", nullable = false)
	private UUID bankAccountId;

	@Column(name = "accounting_account_id")
	private UUID accountingAccountId;

	@Column(name = "expense_date", nullable = false)
	private LocalDate expenseDate;

	@Column(name = "category_encrypted", nullable = false, columnDefinition = "text")
	private String categoryEncrypted;

	@Column(name = "memo_encrypted", columnDefinition = "text")
	private String memoEncrypted;

	@Column(name = "total_amount", nullable = false, precision = 15, scale = 0)
	private BigDecimal totalAmount;

	@Column(name = "allocation_mode", nullable = false, length = 20)
	private String allocationMode;

	@Column(name = "save_as_rule", nullable = false)
	private boolean saveAsRule;

	@Column(name = "rule_key", columnDefinition = "char(64)")
	@JdbcTypeCode(SqlTypes.CHAR)
	private String ruleKey;

	@Column(name = "confirmed_by", nullable = false)
	private UUID confirmedBy;

	@Column(name = "confirmed_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime confirmedAt;

	@Column(name = "deleted_at", columnDefinition = "timestamptz")
	private OffsetDateTime deletedAt;

	@Column(name = "deleted_by")
	private UUID deletedBy;

	/** 은행 출금은 유지하고 이 확정 건만 비활성화합니다. 재시도가 최초 취소 감사를 바꾸지 않습니다. */
	public void cancelBankConfirmation(UUID actor, OffsetDateTime at) {
		if (!"BANK_IMPORT".equals(sourceType) || actor == null || at == null)
			throw new ExpenseException("EXPENSE_CANCEL_NOT_ALLOWED");
		if (canceledBankTransactionId != null)
			return;
		if (bankTransactionId == null || deletedAt != null)
			throw new ExpenseException("EXPENSE_CANCEL_NOT_ALLOWED");
		canceledBankTransactionId = bankTransactionId;
		bankTransactionId = null;
		deletedAt = at;
		deletedBy = actor;
	}

	/** 확정 원본과 배분 이력은 보존하고 수동 지출 삭제를 한 번만 기록해 활성 집계에서 취소합니다. */
	public void removeManual(UUID actor, OffsetDateTime at) {
		if (!"MANUAL".equals(sourceType) || bankTransactionId != null || actor == null || at == null)
			throw new ExpenseException("EXPENSE_DELETE_NOT_ALLOWED");
		if (deletedAt != null)
			return;
		deletedAt = at;
		deletedBy = actor;
	}

	protected Expense() {
	}

	/** 같은 통장·실제 출금일·금액의 은행 원본만 붙이고 기존 과목·배분·확정 이력은 유지합니다. */
	public void attachBank(UUID transaction, UUID property, UUID account, LocalDate date, BigDecimal amount) {
		if (!"MANUAL".equals(sourceType) || deletedAt != null || bankTransactionId != null
		    || !propertyId.equals(property) || !bankAccountId.equals(account) || !expenseDate.equals(date)
		    || totalAmount.compareTo(amount) != 0 || transaction == null)
			throw new ExpenseException("EXPENSE_BANK_LINK_CONFLICT");
		bankTransactionId = transaction;
	}

	/** 은행 원본 삭제 때 연결만 해제하며 지출과 외부 회수는 수동 등록 상태로 계속 유효합니다. */
	public void detachDeletedBank() {
		if (!"MANUAL".equals(sourceType) || bankTransactionId == null || deletedAt != null)
			throw new ExpenseException("EXPENSE_BANK_LINK_CONFLICT");
		bankTransactionId = null;
	}

	public record Share(UUID buildingId, String label, String amount, String percentage) {
	}

	/** 원 단위 합계를 검증하며 비율 절사의 나머지는 관리자가 명시한 한 부담처에만 허용합니다. */
	public static List<BigDecimal> allocate(BigDecimal total, String mode, List<Share> shares) {
		if ("PROPERTY".equals(mode) && total != null && total.signum() > 0 && shares != null && shares.isEmpty())
			return List.of();
		if (total == null || total.signum() <= 0 || shares == null || shares.isEmpty() || shares.size() > 100
		    || !Set.of("EQUAL", "RATIO", "AMOUNT").contains(mode))
			throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
		HashSet<String> keys = new HashSet<String>();
		ArrayList<BigDecimal> result = new ArrayList<BigDecimal>();
		BigDecimal ratio = BigDecimal.ZERO;
		boolean fractional = false;
		for (var share : shares) {
			if (share == null || share.label() == null || share.label().isBlank() || share.label().length() > 100
			    || !keys.add(
			        share.buildingId() == null ? "external:" + share.label().strip() : share.buildingId().toString()))
				throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
			BigDecimal amount;
			try {
				if ("EQUAL".equals(mode))
					amount = total.divide(BigDecimal.valueOf(shares.size()), 0, RoundingMode.UNNECESSARY);
				else if ("RATIO".equals(mode)) {
					if (share.percentage() == null || !share.percentage().matches("[0-9]{1,3}(\\.[0-9]{1,2})?"))
						throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
					var percentage = new BigDecimal(share.percentage());
					if (percentage.signum() <= 0 || percentage.compareTo(new BigDecimal("100")) > 0)
						throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
					ratio = ratio.add(percentage);
					BigDecimal numerator = total.multiply(percentage);
					fractional |= numerator.remainder(new BigDecimal("100")).signum() != 0;
					amount = numerator.divide(new BigDecimal("100"), 0, RoundingMode.DOWN);
				} else {
					if (share.amount() == null || !share.amount().matches("[0-9]{1,15}"))
						throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
					amount = new BigDecimal(share.amount());
				}
			} catch (ArithmeticException exception) {
				throw new ExpenseException("ALLOCATION_REMAINDER_REQUIRED");
			}
			result.add(amount);
		}
		if ("RATIO".equals(mode) && ratio.compareTo(new BigDecimal("100")) != 0)
			throw new ExpenseException("EXPENSE_ALLOCATION_MISMATCH");
		if (fractional)
			result = ratioAmountsWithRemainder(total, shares, result);
		if (result.stream().anyMatch(amount -> amount.signum() <= 0))
			throw new ExpenseException("INVALID_EXPENSE_ALLOCATION");
		if (result.stream().reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(total) != 0)
			throw new ExpenseException("EXPENSE_ALLOCATION_MISMATCH");
		return List.copyOf(result);
	}

	/** 100% 비율의 절사 금액은 보존하고 남은 정수 원 전액을 선택한 한 곳에만 더했는지 확인합니다. */
	private static ArrayList<BigDecimal> ratioAmountsWithRemainder(BigDecimal total, List<Share> shares,
	    List<BigDecimal> baseAmounts) {
		BigDecimal remainder = total.subtract(baseAmounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
		ArrayList<BigDecimal> result = new ArrayList<>();
		int recipients = 0;
		for (int i = 0; i < shares.size(); i++) {
			String input = shares.get(i).amount();
			if (input == null || !input.matches("[0-9]{1,15}"))
				throw new ExpenseException("ALLOCATION_REMAINDER_REQUIRED");
			BigDecimal amount = new BigDecimal(input);
			BigDecimal difference = amount.subtract(baseAmounts.get(i));
			if (difference.signum() != 0) {
				if (difference.compareTo(remainder) != 0 || ++recipients > 1)
					throw new ExpenseException("EXPENSE_ALLOCATION_MISMATCH");
			}
			result.add(amount);
		}
		if (recipients != 1)
			throw new ExpenseException("ALLOCATION_REMAINDER_REQUIRED");
		return result;
	}

	/** 은행 원본은 유지하고 검증된 비용 분류와 당시 배분 방식을 확정 기록으로 남깁니다. */
	public static Expense create(UUID property, UUID transaction, UUID account, LocalDate date,
	    String category, String memo, BigDecimal total,
	    String mode, boolean rule, String key, UUID actor, OffsetDateTime at) {
		return create(property, transaction, account, date, category, memo, total, mode, rule, key, actor, at, null);
	}

	/** 최초 과목은 지출 원본에 보존해 회계 정정과 등록 요청 재시도를 서로 구분합니다. */
	public static Expense create(UUID property, UUID transaction, UUID account, LocalDate date,
	    String category, String memo, BigDecimal total, String mode, boolean rule, String key,
	    UUID actor, OffsetDateTime at, UUID accountingAccountId) {
		return create(property, transaction, account, date, category, memo, total, mode, rule, key, actor, at,
		    accountingAccountId, null);
	}

	/** 수정본은 직전 확정 ID를 보존하여 일반 취소 후 재분류와 구분합니다. */
	public static Expense create(UUID property, UUID transaction, UUID account, LocalDate date,
	    String category, String memo, BigDecimal total, String mode, boolean rule, String key,
	    UUID actor, OffsetDateTime at, UUID accountingAccountId, UUID replacesExpenseId) {
		var e = new Expense();
		e.replacesExpenseId = replacesExpenseId;
		e.id = UUID.randomUUID();
		e.propertyId = property;
		e.bankTransactionId = transaction;
		e.sourceType = "BANK_IMPORT";
		e.bankAccountId = account;
		e.accountingAccountId = accountingAccountId;
		e.expenseDate = date;
		e.categoryEncrypted = category;
		e.memoEncrypted = memo;
		e.totalAmount = total;
		e.allocationMode = mode;
		e.saveAsRule = rule;
		e.ruleKey = key;
		e.confirmedBy = actor;
		e.confirmedAt = at;
		return e;
	}

	/** 은행 원본을 만들지 않고 실제 출금 정보를 보존하며 요청 ID로 중복 등록을 막습니다. */
	public static Expense manual(UUID id, UUID property, UUID account, LocalDate date, String category, String memo,
	    BigDecimal total, String mode, UUID actor, OffsetDateTime at) {
		return manual(id, property, account, date, category, memo, total, mode, actor, at, null);
	}

	/** 수동 지출도 등록 시 선택한 과목을 같은 불변 원본에 함께 기록합니다. */
	public static Expense manual(UUID id, UUID property, UUID account, LocalDate date, String category, String memo,
	    BigDecimal total, String mode, UUID actor, OffsetDateTime at, UUID accountingAccountId) {
		if (id == null || property == null || account == null || date == null || actor == null || at == null
		    || category == null || category.isBlank() || total == null || total.signum() <= 0
		    || total.scale() > 0 || total.precision() > 15 || !Set.of("EQUAL", "RATIO", "AMOUNT", "PROPERTY").contains(mode))
			throw new ExpenseException("INVALID_MANUAL_EXPENSE");
		var e = create(property, null, account, date, category, memo, total, mode, false, null, actor, at, accountingAccountId);
		e.id = id;
		e.sourceType = "MANUAL";
		return e;
	}
}
