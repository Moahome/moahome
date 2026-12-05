package com.moahome.server.closing.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.moahome.server.banking.dto.BankingBalanceResponse;
import com.moahome.server.banking.dto.BankingResponse;
import com.moahome.server.billing.domain.BillingCalendar;
import com.moahome.server.closing.dto.MonthlySettlementClosing;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Action;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Check;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Request;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Result;
import com.moahome.server.closing.dto.MonthlySettlementResponse;
import com.moahome.server.closing.exception.MonthlySettlementException;
import com.moahome.server.closing.repo.MonthlySettlementEventRepository;
import com.moahome.server.closing.repo.MonthlySettlementEventRepository.Event;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.membership.domain.PropertyMemberRole;
import com.moahome.server.payment.dto.PaymentResponse;
import com.moahome.server.property.repo.PropertyRepository;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.property.service.ManagementWriteAccess;
import com.moahome.server.user.service.UserService;

import tools.jackson.databind.ObjectMapper;

@Service
public class MonthlySettlementClosingService {
	private static final Set<String> PENDING = Set.of("PENDING", "ON_HOLD", "TRANSFER_PENDING");

	private final ManagementAccessService access;
	private final PropertyRepository properties;
	private final UserService users;
	private final MonthlySettlementService settlements;
	private final MonthlySettlementEventRepository events;
	private final PaymentTextSecurity security;
	private final ObjectMapper mapper;
	private final Clock clock;

	public MonthlySettlementClosingService(ManagementAccessService access, PropertyRepository properties, UserService users,
	    MonthlySettlementService settlements, MonthlySettlementEventRepository events, @Lazy PaymentTextSecurity security,
	    ObjectMapper mapper, Clock clock) {
		this.access = access;
		this.properties = properties;
		this.users = users;
		this.settlements = settlements;
		this.events = events;
		this.security = security;
		this.mapper = mapper;
		this.clock = clock;
	}

	/** 현재 상태와 버전 이력을 조회합니다. 마감된 달과 선택한 이전 버전은 동일한 확정 자료에서 읽습니다. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public MonthlySettlementResponse get(UUID actor, UUID property, String rawMonth, Integer reportRevision) {
		boolean canManage = access.getManagementContext(actor, property).role() == PropertyMemberRole.ADMIN;
		YearMonth month = rawMonth == null ? BillingCalendar.currentMonth(clock) : BillingCalendar.parseMonth(rawMonth);
		List<Event> history = events.history(property, month.atDay(1));
		Event latest = history.isEmpty() ? null : history.getFirst();
		boolean closed = latest != null && latest.action() == Action.CLOSE;
		LocalDate closedThrough = events.latestClosedMonth(property);
		Event report = reportRevision == null ? (closed ? latest : null) : history.stream()
		    .filter(event -> event.revision() == reportRevision && event.action() == Action.CLOSE)
		    .findFirst().orElseThrow(() -> new MonthlySettlementException(HttpStatus.NOT_FOUND, "SETTLEMENT_REPORT_NOT_FOUND",
		        "선택한 마감 보고서를 찾을 수 없습니다."));
		MonthlySettlementResponse data = report == null ? settlements.get(actor, property, month.toString())
		    : readReport(property, month, report.revision());
		var status = new MonthlySettlementClosing(latest == null ? 0 : latest.revision(), closed,
		    closedThrough != null && !month.atDay(1).isAfter(closedThrough), canManage,
		    canManage && !closed && canClose(month, closedThrough),
		    canManage && closed && month.atDay(1).equals(closedThrough),
		    closedThrough == null ? null : YearMonth.from(closedThrough).toString(), report == null ? null : report.revision(),
		    checks(data, month), history.stream().map(this::display).toList());
		return data.withClosing(status);
	}

	/** 원천 쓰기와 관리 권한 변경에 사용하는 관리대상 잠금 아래에서 점검·자료 저장·상태 변경을 한 번에 커밋합니다. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Result change(UUID actor, UUID property, String rawMonth, Request request) {
		ManagementWriteAccess.requireAdminAndLock(access, properties, actor, property);
		YearMonth month = BillingCalendar.parseMonth(rawMonth);
		String reason = reason(request);
		var replay = events.findRequest(property, request.requestId());
		if (replay.isPresent()) {
			Event previous = replay.get();
			if (!previous.actor().equals(actor) || !previous.month().equals(month.atDay(1))
			    || previous.action() != request.action() || previous.revision() != request.revision() + 1
			    || !Objects.equals(security.decrypt(previous.reasonEncrypted()), reason))
				throw conflict("SETTLEMENT_REQUEST_CONFLICT", "같은 요청으로 다른 마감 처리를 할 수 없습니다.");
			return new Result(previous.revision(), previous.action());
		}
		List<Event> history = events.history(property, month.atDay(1));
		Event latest = history.isEmpty() ? null : history.getFirst();
		int revision = latest == null ? 0 : latest.revision();
		if (request.revision() != revision)
			throw conflict("SETTLEMENT_STATE_CHANGED", "마감 상태가 변경되었습니다. 최신 상태를 확인해주세요.");
		LocalDate closedThrough = events.latestClosedMonth(property);
		int nextRevision = revision + 1;
		String report = null;
		if (request.action() == Action.CLOSE) {
			if ((latest != null && latest.action() == Action.CLOSE) || !canClose(month, closedThrough))
				throw conflict("SETTLEMENT_CLOSE_UNAVAILABLE", "마감할 수 있는 월인지 확인해주세요.");
			MonthlySettlementResponse data = settlements.get(actor, property, rawMonth);
			if (checks(data, month).stream().anyMatch(check -> check.blocking() && check.count() > 0))
				throw conflict("SETTLEMENT_CHECK_FAILED", "월말 점검에서 마감 전 확인할 항목을 처리해주세요.");
			report = security.encryptSettlementReport(scope(property, month, nextRevision),
			    mapper.writeValueAsBytes(reportInputs(data, month)));
		} else if (latest == null || latest.action() != Action.CLOSE || !month.atDay(1).equals(closedThrough)) {
			throw conflict("SETTLEMENT_REOPEN_UNAVAILABLE", "가장 최근에 마감한 월부터 해제해주세요.");
		}
		String actorName = users.requireActive(actor).getDisplayName();
		events.append(property, request.requestId(), new Event(month.atDay(1), nextRevision, request.action(), actor,
		    security.protect(actorName).encrypted(), OffsetDateTime.now(clock), reason == null ? null : security.protect(reason).encrypted()), report);
		return new Result(nextRevision, request.action());
	}

	/** 같은 월의 이력이 현재 마감인지와 별개로 매번 보존되며 보고서에는 선택한 마감 번호가 표시됩니다. */
	private MonthlySettlementResponse readReport(UUID property, YearMonth month, int revision) {
		return mapper.readValue(security.decryptSettlementReport(scope(property, month, revision),
		    events.report(property, month.atDay(1), revision)), MonthlySettlementResponse.class);
	}

	private String scope(UUID property, YearMonth month, int revision) {
		return property + ":" + month + ":" + revision;
	}

	/** 표시·집계에 필요한 원천만 버전에 남깁니다. 조회 전용 상세나 이후 월의 거래는 확정본의 일부가 아닙니다. */
	private MonthlySettlementResponse reportInputs(MonthlySettlementResponse data, YearMonth month) {
		var bank = data.banking();
		var balances = data.balances();
		var ledger = data.payments();
		LocalDate end = month.atEndOfMonth();
		String reportMonth = month.toString();
		var receipts = ledger.payments().stream().filter(payment -> !payment.date().isAfter(end))
		    .map(payment -> new PaymentResponse.Payment(payment.id(), payment.source(), payment.status(), payment.accountId(),
		        payment.date(), YearMonth.from(payment.date()).equals(month) ? payment.payer() : "", payment.amount(), payment.unitId(),
		        null, List.of(), payment.linkedPaymentId(), payment.bankTransactionId(), null, null, null, null,
		        payment.receiptType(), payment.incomeCategory(), null)).toList();
		var receiptIds = receipts.stream().map(PaymentResponse.Payment::id).collect(Collectors.toSet());
		var banking = new BankingResponse.Workspace(bank.propertyId(), bank.asOf(), bank.buildings(), List.of(),
		    bank.rows().stream().map(row -> new BankingResponse.Transaction(row.id(), row.accountId(), row.date(), null, row.payer(),
		        null, row.amount(), row.balance(), row.direction(), "", row.paymentId(), row.status(), row.unitId(), "",
		        row.expense() == null ? null : new BankingResponse.Expense(row.expense().id(), row.expense().category(), null,
		            row.expense().mode(), false, List.of()), null, row.receiptType(), row.transferCandidate(), row.transferId(),
		        row.sourceType(), row.transferAccountId(), row.automaticTransfer(), List.of())).toList(), List.of(), bank.accounts());
		var cash = new BankingBalanceResponse.Workspace(balances.propertyId(), balances.month(), balances.cutoffDate(),
		    null, null, balances.buildings(), List.of(), balances.externals().stream()
		        .filter(item -> YearMonth.from(item.date()).equals(month)).toList(), List.of(), List.of(), balances.accounts(),
		    null, null, null, false, balances.startMonth());
		var units = ledger.units().stream().map(unit -> new PaymentResponse.Unit(unit.id(), unit.label(), unit.status(),
		    unit.eligible(), unit.representativeId(), unit.representativeName(), List.of(), unit.buildingName())).toList();
		var payments = new PaymentResponse.Ledger(ledger.propertyId(), ledger.asOf(), ledger.accounts(), units,
		    ledger.charges().stream().filter(charge -> charge.month().compareTo(reportMonth) <= 0).toList(), receipts, List.of(),
		    ledger.openingCredits().stream().filter(credit -> !credit.date().isAfter(end)).toList(), ledger.buildings(),
		    ledger.refunds().stream().filter(refund -> receiptIds.contains(refund.paymentId())).toList());
		return new MonthlySettlementResponse(data.propertyId(), data.month(), data.generatedAt(), banking, cash, payments);
	}

	/** 현재 기준으로 계산할 수 없는 잔액과 실제 처리 대기 거래만 차단합니다. 정상 취소나 미회수는 기존 점검에 남깁니다. */
	private List<Check> checks(MonthlySettlementResponse data, YearMonth month) {
		int pending = (int) data.banking().rows().stream().filter(row -> PENDING.contains(row.status())).count();
		int unknownAccounts = (int) data.balances().accounts().stream().filter(account -> account.calculatedBalance() == null
		    || account.calculationBasisDate() == null || account.calculationBasisDate().isAfter(month.atEndOfMonth())).count();
		int unknownBuildings = (int) data.balances().buildings().stream()
		    .filter(building -> building.startBalance() == null || building.balance() == null).count();
		return List.of(new Check("classification", pending, true),
		    new Check("accounts", data.balances().accounts().isEmpty() ? 1 : unknownAccounts, true),
		    new Check("buildings", unknownBuildings, true));
	}

	/** 처음 마감할 지난 월은 선택할 수 있고 이후에는 이월이 끊기지 않도록 다음 달만 마감합니다. */
	private boolean canClose(YearMonth month, LocalDate closedThrough) {
		return month.isBefore(BillingCalendar.currentMonth(clock))
		    && (closedThrough == null || month.equals(YearMonth.from(closedThrough).plusMonths(1)));
	}

	private String reason(Request request) {
		String value = request.reason() == null ? "" : request.reason().strip();
		if ((request.action() == Action.REOPEN && value.isBlank()) || (request.action() == Action.CLOSE && !value.isBlank()))
			throw new IllegalArgumentException("Invalid settlement action reason");
		return value.isEmpty() ? null : value;
	}

	private MonthlySettlementClosing.Event display(Event event) {
		return new MonthlySettlementClosing.Event(event.revision(), event.action(), security.decrypt(event.actorNameEncrypted()),
		    event.actedAt(), security.decrypt(event.reasonEncrypted()));
	}

	private MonthlySettlementException conflict(String code, String message) {
		return new MonthlySettlementException(HttpStatus.CONFLICT, code, message);
	}
}
