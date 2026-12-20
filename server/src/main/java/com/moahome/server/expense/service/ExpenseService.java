package com.moahome.server.expense.service;

import com.moahome.server.accounting.service.ExpenseAccountService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import com.moahome.server.banking.domain.BankTransaction;
import com.moahome.server.banking.dto.*;
import com.moahome.server.banking.service.BankTransactionKeys;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.common.validation.TextValues;
import com.moahome.server.expense.domain.*;
import com.moahome.server.expense.repo.*;
import com.moahome.server.expense.exception.ExpenseException;
import com.moahome.server.property.domain.BuildingStatus;
import com.moahome.server.property.repo.BuildingRepository;
import com.moahome.server.property.repo.PropertyRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExpenseService {
	private final ExpenseRepository expenses;

	private final ExpenseAllocationRepository allocations;

	private final BuildingRepository buildings;

	private final PaymentTextSecurity security;

	private final Clock clock;
	private final ExpenseAccountService expenseAccounts;
	private final PropertyRepository properties;
	private final ExpenseBankLinkRepository bankLinks;

	public ExpenseService(ExpenseRepository expenses, ExpenseAllocationRepository allocations,
	    BuildingRepository buildings, @Lazy PaymentTextSecurity security, Clock clock, PropertyRepository properties,
	    ExpenseAccountService expenseAccounts, ExpenseBankLinkRepository bankLinks) {
		this.expenses = expenses;
		this.allocations = allocations;
		this.buildings = buildings;
		this.security = security;
		this.clock = clock;
		this.properties = properties;
		this.expenseAccounts = expenseAccounts;
		this.bankLinks = bankLinks;
	}

	/** 호출자가 확보한 관리대상 잠금 안에서 미확정 출금과 수동 지출을 일대일로 연결합니다. */
	@Transactional
	public void linkBank(BankTransaction original, UUID expenseId, UUID actor) {
		var previous = bankLinks.findById(original.getId());
		if (previous.isPresent()) {
			if (!previous.get().getExpenseId().equals(expenseId)
			    || !previous.get().getPropertyId().equals(original.getPropertyId()))
				throw new ExpenseException("EXPENSE_BANK_LINK_CONFLICT");
			// 삭제 후 늦게 도착한 재시도는 현재 결과만 반환하고 은행 원본이나 연결을 되살리지 않습니다.
			return;
		}
		if (!"EXPENSE".equals(original.getDirection()) || original.getDeletedAt() != null
		    || original.isTransferCandidate() || expenses.findByBankTransactionId(original.getId()).isPresent())
			throw new ExpenseException("EXPENSE_BANK_LINK_CONFLICT");
		Expense expense = expenses.findById(expenseId)
		    .orElseThrow(() -> new ExpenseException("EXPENSE_BANK_LINK_CONFLICT"));
		expense.attachBank(original.getId(), original.getPropertyId(), original.getBankAccountId(),
		    original.getTransactionDate(), original.getAmount());
		bankLinks.saveAndFlush(ExpenseBankLink.create(expense, original.getId(), actor, OffsetDateTime.now(clock)));
		expenses.flush();
	}

	/** 삭제 후 늦게 도착한 같은 파일·선택의 재시도는 감사만 확인하며 원본·연결을 복원하지 않습니다. */
	public boolean replayDeletedUpload(UUID property, UUID account, String key, UUID expenseId) {
		List<ExpenseBankLink> history = bankLinks.findUploadHistory(property, account, key);
		if (history.isEmpty())
			return false;
		if (history.stream().anyMatch(link -> !expenseId.equals(link.getExpenseId())))
			throw new ExpenseException("EXPENSE_BANK_LINK_CONFLICT");
		return true;
	}

	/** 호출자는 관리대상 잠금·권한을 먼저 확보합니다. 비용과 동별 배분을 함께 저장해 부분 확정을 막습니다. */
	@Transactional
	public void confirm(BankTransaction original, BankingRequests.Expense request, UUID actor) {
		if (original.isTransferCandidate())
			throw new ExpenseException("BANK_TRANSFER_CONFLICT");
		if (!"EXPENSE".equals(original.getDirection()) || original.getDeletedAt() != null)
			throw new ExpenseException("INVALID_BANK_SELECTION");
		// 같은 파일 재전송이나 다른 창의 이전 확정 요청으로 취소된 분류가 되살아나지 않게 합니다.
		List<Expense> history = expenses.findConfirmationHistory(original.getPropertyId(), original.getId());
		if (request.expenseRevision() != history.stream().filter(e -> e.getCanceledBankTransactionId() != null).count())
			throw new ExpenseException("EXPENSE_REVISION_CONFLICT");
		List<Expense.Share> shares = shares(original.getPropertyId(), request);
		List<BigDecimal> amounts = Expense.allocate(original.getAmount(), request.mode(), shares);
		String category = TextValues.required(request.category(), 100), note = TextValues.optional(request.note(), 500);
		var previous = history.stream().filter(e -> original.getId().equals(e.getBankTransactionId())).findFirst();
		if (previous.isPresent()) {
			var e = previous.get();
			expenseAccounts.requireSameInitial(original.getPropertyId(), e.getAccountingAccountId(), request.accountCode());
			List<ExpenseAllocation> saved = allocations.findByPropertyIdOrderBySortOrderAsc(original.getPropertyId())
			    .stream().filter(a -> e.getId().equals(a.getExpenseId())).toList();
			boolean same = category.equals(security.decrypt(e.getCategoryEncrypted()))
			    && Objects.equals(note, security.decrypt(e.getMemoEncrypted()))
			    && request.mode().equals(e.getAllocationMode()) && request.saveAsRule() == e.isSaveAsRule()
			    && saved.size() == shares.size();
			for (int i = 0; same && i < shares.size(); i++)
				same = Objects.equals(saved.get(i).getBuildingId(), shares.get(i).buildingId())
				    && security.decrypt(saved.get(i).getTargetLabelEncrypted()).equals(shares.get(i).label())
				    && saved.get(i).getAllocatedAmount().compareTo(amounts.get(i)) == 0
				    && Objects.equals(saved.get(i).getPercentage(), percentage(shares.get(i), request.mode()));
			if (!same)
				throw new ExpenseException("BANK_REQUEST_CONFLICT");
			return;
		}
		// 같은 조건은 중복 후보일 뿐입니다. 별개 거래라는 명시적 확인 없이 새 지출을 만들지 않습니다.
		if (!request.separateExpense() && expenses.existsManualCandidate(original.getPropertyId(),
		    original.getBankAccountId(), original.getTransactionDate(), original.getAmount()))
			throw new ExpenseException("EXPENSE_DUPLICATE_REVIEW_REQUIRED");
		saveBank(original, request, actor, category, note, shares, amounts, null, true);
	}

	/** 수정 전 확정의 배분과 본문을 보존하고 같은 출금에 새 확정을 연결합니다. */
	@Transactional
	public void correct(BankTransaction original, Expense previous, BankingRequests.Expense request, UUID actor,
	    boolean allowAutomaticAccount) {
		var shares = shares(original.getPropertyId(), request);
		var amounts = Expense.allocate(original.getAmount(), request.mode(), shares);
		String category = TextValues.required(request.category(), 100);
		String note = TextValues.optional(request.note(), 500);

		// 원본 FK의 유일 제약을 먼저 해제합니다. 이후 과목·배분 저장이 실패하면 이전 확정도 롤백됩니다.
		previous.cancelBankConfirmation(actor, OffsetDateTime.now(clock));
		expenses.flush();
		saveBank(original, request, actor, category, note, shares, amounts, previous.getId(), allowAutomaticAccount);
	}

	/** 신규 확정과 수정 모두 출금 원본에서만 금액·날짜·통장을 가져옵니다. */
	private void saveBank(BankTransaction original, BankingRequests.Expense request, UUID actor, String category,
	    String note, List<Expense.Share> shares, List<BigDecimal> amounts, UUID previousId, boolean allowAutomaticAccount) {
		var expense = expenses.saveAndFlush(Expense.create(original.getPropertyId(), original.getId(),
		    original.getBankAccountId(), original.getTransactionDate(),
		    security.protect(category).encrypted(), note == null ? null : security.protect(note).encrypted(),
		    original.getAmount(), request.mode(), request.saveAsRule(),
		    BankTransactionKeys.ruleKey(security.decrypt(original.getPayerNameEncrypted()), security), actor,
		    OffsetDateTime.now(clock), expenseAccounts.select(original.getPropertyId(), request.accountCode(), actor),
		    previousId));
		expenseAccounts.remember(expense, allowAutomaticAccount ? category : null, actor);
		ArrayList<ExpenseAllocation> parts = new ArrayList<ExpenseAllocation>();
		for (int i = 0; i < shares.size(); i++) {
			var share = shares.get(i);
			parts.add(ExpenseAllocation.create(original.getPropertyId(), expense.getId(), share.buildingId(),
			    security.protect(share.label()).encrypted(), amounts.get(i), percentage(share, request.mode()), i));
		}
		allocations.saveAllAndFlush(parts);
	}

	/** 호출자가 권한·통장·날짜·관리대상 잠금을 확보한 뒤 지출과 배분을 원자적으로 기록합니다. */
	@Transactional
	public void manual(UUID property, BankingRequests.ManualExpense request, UUID actor) {
		if (request.amount() == null || !request.amount().matches("[0-9]{1,15}")
		    || new BigDecimal(request.amount()).signum() <= 0)
			throw new ExpenseException("INVALID_MANUAL_EXPENSE");
		var previous = expenses.findById(request.id());
		if (previous.isPresent()) {
			if (previous.get().getDeletedAt() != null)
				throw new ExpenseException("BANK_REQUEST_CONFLICT");
			requireSameManual(previous.get(), property, request, actor);
			expenseAccounts.requireSameInitial(property, previous.get().getAccountingAccountId(), request.accountCode());
			return;
		}
		var input = request.expense();
		List<Expense.Share> shares = shares(property, input);
		var total = new BigDecimal(request.amount());
		List<BigDecimal> amounts = Expense.allocate(total, request.mode(), shares);
		String category = TextValues.required(request.category(), 100);
		String note = TextValues.optional(request.note(), 500);
		var expense = expenses.saveAndFlush(Expense.manual(request.id(), property, request.accountId(), request.date(),
		    security.protect(category).encrypted(), note == null ? null : security.protect(note).encrypted(), total,
		    request.mode(), actor, OffsetDateTime.now(clock), expenseAccounts.select(property, request.accountCode(), actor)));
		expenseAccounts.remember(expense, category, actor);
		ArrayList<ExpenseAllocation> parts = new ArrayList<>();
		for (int i = 0; i < shares.size(); i++) {
			var share = shares.get(i);
			parts.add(ExpenseAllocation.create(property, expense.getId(), share.buildingId(),
			    security.protect(share.label()).encrypted(), amounts.get(i), percentage(share, request.mode()), i));
		}
		allocations.saveAllAndFlush(parts);
	}

	/** 같은 요청의 응답 유실 재시도는 당시 배분을 비교해 동 이름·활성 상태가 바뀌어도 중복 생성하지 않습니다. */
	private void requireSameManual(Expense saved, UUID property, BankingRequests.ManualExpense request, UUID actor) {
		if (!property.equals(saved.getPropertyId()) || !"MANUAL".equals(saved.getSourceType())
		    || !actor.equals(saved.getConfirmedBy()) || !request.accountId().equals(saved.getBankAccountId())
		    || !request.date().equals(saved.getExpenseDate())
		    || saved.getTotalAmount().compareTo(new BigDecimal(request.amount())) != 0)
			throw new ExpenseException("BANK_REQUEST_CONFLICT");
		requireSameBody(saved, request.expense());
	}

	/** 응답 유실 시 같은 사용자의 동일한 수정본만 성공으로 인정하며 나중의 수정을 되돌리지 않습니다. */
	public void requireSameCorrection(Expense saved, BankingRequests.Expense request, UUID actor) {
		if (saved.getDeletedAt() != null || !actor.equals(saved.getConfirmedBy()))
			throw new ExpenseException("EXPENSE_REVISION_CONFLICT");
		expenseAccounts.requireSameInitial(saved.getPropertyId(), saved.getAccountingAccountId(), request.accountCode());
		requireSameBody(saved, request);
	}

	/** 수정 요청과 수동 등록 재시도 모두 당시 저장한 부담처와 원 단위 금액을 비교합니다. */
	private void requireSameBody(Expense saved, BankingRequests.Expense request) {
		List<ExpenseAllocation> parts = allocations.findByPropertyIdOrderBySortOrderAsc(saved.getPropertyId()).stream()
		    .filter(a -> saved.getId().equals(a.getExpenseId())).toList();
		if (saved.isSaveAsRule() != request.saveAsRule()
		    || !request.mode().equals(saved.getAllocationMode())
		    || !TextValues.required(request.category(), 100).equals(security.decrypt(saved.getCategoryEncrypted()))
		    || !Objects.equals(TextValues.optional(request.note(), 500), security.decrypt(saved.getMemoEncrypted()))
		    || parts.size() != request.allocations().size())
			throw new ExpenseException("BANK_REQUEST_CONFLICT");
		ArrayList<Expense.Share> shares = new ArrayList<>();
		for (int i = 0; i < parts.size(); i++) {
			var input = request.allocations().get(i);
			var part = parts.get(i);
			String label = security.decrypt(part.getTargetLabelEncrypted());
			if (!Objects.equals(input.buildingId(), part.getBuildingId())
			    || (input.buildingId() == null && !label.equals(TextValues.required(input.label(), 100))))
				throw new ExpenseException("BANK_REQUEST_CONFLICT");
			shares.add(new Expense.Share(input.buildingId(), label, input.amount(), input.percentage()));
		}
		List<BigDecimal> amounts = Expense.allocate(saved.getTotalAmount(), request.mode(), shares);
		for (int i = 0; i < parts.size(); i++) {
			if (parts.get(i).getAllocatedAmount().compareTo(amounts.get(i)) != 0
			    || !Objects.equals(parts.get(i).getPercentage(), percentage(shares.get(i), request.mode())))
				throw new ExpenseException("BANK_REQUEST_CONFLICT");
		}
	}

	/** 부담 동은 같은 관리대상의 활성 동만 허용하고 당시 명칭을 스냅샷으로 저장합니다. */
	private List<Expense.Share> shares(UUID property, BankingRequests.Expense request) {
		if ("PROPERTY".equals(request.mode())) {
			if (properties.findById(property).orElseThrow().isHasBuildings() || !request.allocations().isEmpty())
				throw new ExpenseException("INVALID_EXPENSE_TARGET");
			return List.of();
		}
		return request.allocations().stream().map(a -> {
			String label = a.buildingId() == null ? TextValues.required(a.label(), 100)
			    : buildings.findById(a.buildingId())
			        .filter(v -> property.equals(v.getPropertyId()) && v.getDeletedAt() == null
			            && v.getStatus() == BuildingStatus.ACTIVE)
			        .orElseThrow(() -> new ExpenseException("INVALID_EXPENSE_TARGET")).getName();
			return new Expense.Share(a.buildingId(), label, a.amount(), a.percentage());
		}).toList();
	}

	private BigDecimal percentage(Expense.Share share, String mode) {
		return "RATIO".equals(mode) ? new BigDecimal(share.percentage()).setScale(2) : null;
	}
}
