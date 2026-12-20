package com.moahome.server.payment.repo;

import com.moahome.server.banking.service.BankTransferPostingService;
import com.moahome.server.expense.service.PayableService;
import com.moahome.server.expense.service.PayableSourceService;
import com.moahome.server.expense.dto.PayableRequests;
import com.moahome.server.accounting.service.AccountLedgerService;
import com.moahome.server.accounting.service.AccountLedgerBankService;
import com.moahome.server.accounting.service.AccountLedgerAssetService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import jakarta.validation.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import com.moahome.server.auth.exception.AuthException;
import com.moahome.server.auth.support.MutableClock;
import com.moahome.server.auth.support.RedisTestServer;
import com.moahome.server.banking.dto.BankAccountSettings;
import com.moahome.server.banking.dto.BankBalanceCheckRequests;
import com.moahome.server.banking.dto.BankingBalanceRequests;
import com.moahome.server.banking.dto.BankingRequests;
import com.moahome.server.banking.service.BankAccountService;
import com.moahome.server.banking.service.BankBalanceCheckService;
import com.moahome.server.banking.service.BankTransactionReader;
import com.moahome.server.banking.service.BankingBalanceService;
import com.moahome.server.banking.service.BankingService;
import com.moahome.server.banking.service.IncomeAllocationService;
import com.moahome.server.billing.domain.BillingMode;
import com.moahome.server.billing.dto.BillingSettingsRequest;
import com.moahome.server.billing.dto.OpeningBalanceRequest;
import com.moahome.server.billing.dto.InitialBalanceCorrection;
import com.moahome.server.billing.dto.OpeningBalanceResponse;
import com.moahome.server.billing.exception.BillingException;
import com.moahome.server.billing.service.*;
import com.moahome.server.common.security.*;
import com.moahome.server.config.InvitationCredentialMigrationCallback;
import com.moahome.server.config.PhoneSecurityProperties;
import com.moahome.server.expense.service.ExpenseService;
import com.moahome.server.accounting.dto.AccountingRequests;
import com.moahome.server.accounting.exception.AccountingException;
import com.moahome.server.accounting.service.AccountingTransferService;
import com.moahome.server.accounting.service.AccountingWriteService;
import com.moahome.server.accounting.service.IncomeStatementService;
import com.moahome.server.accounting.service.ExpenseAccountService;
import com.moahome.server.membership.domain.PropertyMemberRole;
import com.moahome.server.membership.domain.ResidentInviteCode;
import com.moahome.server.membership.dto.MemberRequests;
import com.moahome.server.membership.dto.ResidentInvitations;
import com.moahome.server.membership.dto.SignupRequests;
import com.moahome.server.membership.repo.RedisInvitationCodeRepository;
import com.moahome.server.membership.service.MemberManagementService;
import com.moahome.server.membership.service.MembershipRequestService;
import com.moahome.server.membership.service.ResidentInvitationService;
import com.moahome.server.membership.service.ResidentJoinCodeService;
import com.moahome.server.payment.dto.*;
import com.moahome.server.common.error.BusinessException;
import com.moahome.server.payment.service.CumulativePaymentService;
import com.moahome.server.payment.service.PayerMatchService;
import com.moahome.server.payment.service.PaymentService;
import com.moahome.server.payment.service.PaymentRefundService;
import com.moahome.server.property.dto.PropertyRegistrationRequest;
import com.moahome.server.property.dto.PropertyRegistrationRequest.UnitInput;
import com.moahome.server.property.dto.RegistrationOpeningInput;
import com.moahome.server.property.dto.RegistrationBankImport;
import com.moahome.server.property.dto.RegistrationManualTransaction;
import com.moahome.server.property.exception.RegistrationException;
import com.moahome.server.property.repo.PropertyRegistrationLock;
import com.moahome.server.property.service.*;
import com.moahome.server.property.support.*;
import com.moahome.server.resident.dto.ResidentDeleteRequest;
import com.moahome.server.resident.dto.ResidentUpdateRequest;
import com.moahome.server.resident.service.*;
import com.moahome.server.user.domain.User;
import com.moahome.server.user.repo.UserRepository;
import com.moahome.server.user.service.UserService;
import com.moahome.server.user.support.PostgresTestServer;

import static org.assertj.core.api.Assertions.*;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import({AccountLedgerBankService.class, PayableService.class, PayableSourceService.class, AccountLedgerService.class, AccountLedgerAssetService.class, BankBillingStartService.class, InitialBalanceCorrections.class, BankBalanceCheckService.class,
        InvitationCredentialMigrationCallback.class,
        IncomeAllocationService.class,
        BankAccountService.class,
        BankingBalanceService.class,
        BankingService.class, PaymentRefundService.class,
        BankTransferPostingService.class,
        ExpenseService.class,
        ExpenseAccountService.class, AccountingTransferService.class, AccountingWriteService.class, IncomeStatementService.class, BillingIncomeSourceService.class,
        CumulativePaymentService.class, PaymentService.class,
        PayerMatchService.class,
        BankTransactionReader.class, BillingTemplates.class, BillingGenerationService.class, BillingService.class,
        PropertyRegistrationService.class, RegistrationOpeningService.class, RegistrationBankImportService.class, PropertyRegistrationLock.class,
        ManagementAccessService.class, UserService.class, OpeningBalanceService.class,
        MemberManagementService.class,
        MembershipRequestService.class,
        ResidentInvitationService.class,
        ResidentJoinCodeService.class, ResidentRegistrationService.class,
        ResidentManagementService.class, ResidentPhoneRetentionService.class, ResidentListService.class,
        RedisInvitationCodeRepository.class, PaymentPersistenceTest.TestBeans.class})
@ActiveProfiles("database-test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PaymentPersistenceTest {
	static final PostgresTestServer POSTGRES = new PostgresTestServer();

	static final RedisTestServer REDIS =
	    new RedisTestServer();

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	PayableService payables;
	@Autowired
	AccountLedgerService accountLedger;
	@Autowired
	PaymentService service;
	@Autowired
	PaymentRefundService paymentRefunds;

	@Autowired
	BankAccountService bankAccountSettings;

	@Autowired
	BankingService banking;

	@Autowired
	AccountingWriteService accountingWrites;

	@Autowired
	IncomeStatementService incomeStatements;

	@Autowired
	BankingBalanceService cashBalances;

	@Autowired
	BankBalanceCheckService balanceChecks;

	@Autowired
	OpeningBalanceService opening;

	@Autowired
	BankBillingStartService bankBilling;

	@Autowired
	MemberManagementService memberManagement;

	@Autowired
	MembershipRequestService signupRequests;

	@Autowired
	ResidentManagementService residentManagement;

	@Autowired
	PhoneSecurity phoneSecurity;

	@Autowired
	ResidentListService residentLists;

	@Autowired
	BillingGenerationService billing;

	@Autowired
	BillingService billingSettings;

	@Autowired
	PropertyRegistrationService registration;
	@Autowired
	RegistrationBankImportService registrationImports;

	@Autowired
	UserRepository users;

	@Autowired
	MutableClock clock;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	PlatformTransactionManager transactionManager;

	UUID user, property, unit, otherUnit, charge;

	@DynamicPropertySource
	static void infrastructure(DynamicPropertyRegistry r) {
		r.add("spring.datasource.url", POSTGRES::jdbcUrl);
		r.add("spring.datasource.username", POSTGRES::username);
		r.add("spring.datasource.password", () -> "");
	}

	/** 완납 입금의 자동 매칭은 조회 때 차감하지 않고 실제 출금을 확정하면 기존 충당을 되돌립니다. */
	@Test
	void automaticRefundMatchesFullyPaidReceiptAndReleasesAllocationOnlyOnConfirmation() {
		UUID source = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김대표,50000"))
			.payments().getFirst().id();
		var match = paymentRefunds.match(user, property,
			new PaymentRefundRequests.Match(LocalDate.of(2026, 10, 15), "50000", "김 대 표"));
		assertThat(match.status()).isEqualTo("MATCHED");
		assertThat(match.candidate().paymentId()).isEqualTo(source);
		assertThat(count("payment_refunds")).isZero();
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class)).isEqualTo(1);
		UUID outgoing = refundOutgoing("50000", "김 대 표");
		var request = new PaymentRefundRequests.Create(UUID.randomUUID(), outgoing, source);
		var saved = paymentRefunds.confirmAutomatic(user, property, request);
		assertThat(paymentRefunds.confirmAutomatic(user, property, request)).isEqualTo(saved);
		assertThat(count("payment_refunds")).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class)).isZero();
		assertThat(count("expenses")).isZero();
		paymentRefunds.cancel(user, property, saved.id());
		assertThat(paymentRefunds.confirmAutomatic(user, property, request).status()).isEqualTo("CANCELED");
	}

	@Test
	void automaticRefundDoesNotGuessWrongNamesAmountsOrLaterReceipts() {
		UUID source = refundSource();
		LocalDate date = LocalDate.of(2026, 10, 15);
		assertThat(paymentRefunds.match(user, property, new PaymentRefundRequests.Match(date, "50000", "다른이름")).status())
			.isEqualTo("NO_MATCH");
		assertThat(paymentRefunds.match(user, property, new PaymentRefundRequests.Match(date, "49000", "김대표")).status())
			.isEqualTo("AMOUNT_MISMATCH");
		assertThat(paymentRefunds.match(user, property, new PaymentRefundRequests.Match(date.minusDays(3), "50000", "김대표")).status())
			.isEqualTo("NO_MATCH");
		UUID outgoing = refundOutgoing("50000", "다른이름");
		assertThatThrownBy(() -> paymentRefunds.confirmAutomatic(user, property,
			new PaymentRefundRequests.Create(UUID.randomUUID(), outgoing, source))).isInstanceOf(BusinessException.class);
		assertThat(count("payment_refunds")).isZero();
	}

	@Test
	void automaticRefundRejectsMultipleReceiptsAndHomonymousHouseholds() {
		refundSource();
		service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-14,김대표,50000"));
		assertThat(paymentRefunds.match(user, property,
			new PaymentRefundRequests.Match(LocalDate.of(2026, 10, 15), "50000", "김대표")).status()).isEqualTo("AMBIGUOUS");
		UUID otherReceipt = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(otherReceipt, otherUnit, LocalDate.of(2026, 10, 15),
			"50000", null, "HOUSEHOLD", "김대표", null, null, null));
		service.confirm(user, property, otherReceipt, new PaymentRequests.Confirm(otherUnit, null, null));
		assertThat(paymentRefunds.match(user, property,
			new PaymentRefundRequests.Match(LocalDate.of(2026, 10, 15), "50000", "김대표")).status()).isEqualTo("AMBIGUOUS");
	}

	@Test
	void automaticRefundRechecksBudgetAfterThePreviewInsteadOfTrustingBrowserSelection() {
		UUID source = refundSource();
		assertThat(paymentRefunds.match(user, property,
			new PaymentRefundRequests.Match(LocalDate.of(2026, 10, 15), "50000", "김대표")).status()).isEqualTo("MATCHED");
		UUID partial = refundOutgoing("20000", "부분반환");
		paymentRefunds.confirm(user, property, new PaymentRefundRequests.Create(UUID.randomUUID(), partial, source));
		UUID outgoing = refundOutgoing("50000", "김대표");
		assertThatThrownBy(() -> paymentRefunds.confirmAutomatic(user, property,
			new PaymentRefundRequests.Create(UUID.randomUUID(), outgoing, source))).isInstanceOf(BusinessException.class);
		assertThat(count("payment_refunds")).isEqualTo(1);
	}

	@Test
	void automaticRefundUploadPreservesRequestOnReplayAndRollsBackOverlappingRows() {
		UUID source = refundSource();
		var file = csv("거래일,적요,출금액,입금액\n2026-10-14,김대표,50000,0\n2026-10-15,김대표,50000,0");
		var preview = banking.preview(user, property, file);
		List<BankingRequests.Selection> choices = preview.rows().stream().map(row -> new BankingRequests.Selection(
			row.id(), null, null, null, null, null, false, null, null, null, null, source, UUID.randomUUID(), true)).toList();
		long originals = count("bank_transactions");
		assertThatThrownBy(() -> banking.upload(user, property, file, new BankingRequests.Import(choices)))
			.isInstanceOf(BusinessException.class);
		assertThat(count("payment_refunds")).isZero();
		assertThat(count("bank_transactions")).isEqualTo(originals);
		var selection = new BankingRequests.Import(List.of(choices.getFirst()));
		banking.upload(user, property, file, selection);
		banking.upload(user, property, file, selection);
		assertThat(count("payment_refunds")).isEqualTo(1);
		assertThat(count("expenses")).isZero();
	}

	/** 실수로 보낸 두 번째 입금만 반환하고 원입금·출금과 재시도·취소 이력을 보존합니다. */
	@Test
	void refundsUnusedOriginalReceiptWithoutCostAndNeverReusesReturnedMoney() {
		var source = refundSource();
		UUID outgoing = refundOutgoing("50000", "반환");
		UUID requestId = UUID.randomUUID();
		var request = new PaymentRefundRequests.Create(requestId, outgoing, source);
		assertThat(paymentRefunds.candidates(user, property, LocalDate.of(2026, 10, 15)))
			.anyMatch(c -> c.paymentId().equals(source) && c.available().equals("50000"));
		var saved = paymentRefunds.confirm(user, property, request);
		assertThat(paymentRefunds.confirm(user, property, request)).isEqualTo(saved);
		assertThat(count("payment_refunds")).isEqualTo(1);
		assertThat(count("expenses")).isZero();
		assertThat(service.workspace(user, property).refunds()).hasSize(1);
		var row = banking.workspace(user, property).rows().stream().filter(t -> t.id().equals(outgoing)).findFirst().orElseThrow();
		assertThat(row.status()).isEqualTo("CONFIRMED");
		assertThat(row.expense().accountCode()).isEqualTo("102");
		assertThat(row.expense().refundPaymentId()).isEqualTo(source);
		assertThat(row.expense().refundPayer()).isEqualTo("김대표");
		assertThat(row.expense().refundUnitLabel()).isEqualTo(service.workspace(user, property).units().stream()
			.filter(value -> value.id().equals(unit)).findFirst().orElseThrow().label());
		var statement = incomeStatements.get(user, property, "2026-10", "2026-10", null);
		assertThat(statement.expenses()).noneMatch(e -> e.id().equals(saved.id()));
		assertThat(statement.issues()).noneMatch(e -> saved.id().equals(e.expenseId()));
		assertThatThrownBy(() -> service.cancel(user, property, source, "잘못 선택"))
			.isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(outgoing))))
			.isInstanceOf(Exception.class);
		clock.set(Instant.parse("2026-11-01T00:00:00Z"));
		billing.generate(property, YearMonth.of(2026, 11));
		assertThat(jdbc.queryForObject("select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
			.isEqualTo("50000");
		paymentRefunds.cancel(user, property, requestId);
		paymentRefunds.cancel(user, property, requestId);
		assertThat(jdbc.queryForObject("select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
			.isEqualTo("100000");
		assertThat(paymentRefunds.confirm(user, property, request).status()).isEqualTo("CANCELED");
		assertThat(service.workspace(user, property).refunds()).isEmpty();
	}

	/** 납부 완료 입금도 부분·전액 환급하고 환급 취소 때 같은 청구에 다시 충당할 수 있어야 합니다. */
	@Test
	void paidReceiptCanBeRefundedPartiallyAndFullyWithoutLosingAllocationHistory() {
		UUID source = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김대표,50000"))
			.payments().getFirst().id();
		LocalDate date = LocalDate.of(2026, 10, 15);
		assertThat(paymentRefunds.candidates(user, property, date))
			.anyMatch(c -> c.paymentId().equals(source) && c.available().equals("50000"));
		UUID first = UUID.randomUUID();
		var request = new PaymentRefundRequests.Create(first, refundOutgoing("20000", "부분환급"), source);
		var saved = paymentRefunds.confirm(user, property, request);
		assertThat(paymentRefunds.confirm(user, property, request)).isEqualTo(saved);
		assertThat(jdbc.queryForObject("select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
			.isEqualTo("30000");
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='CANCELED'", Long.class)).isEqualTo(1);
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).households())
			.anyMatch(h -> h.unitId().equals(unit) && h.receivable().equals("20000"));
		UUID second = UUID.randomUUID();
		paymentRefunds.confirm(user, property,
			new PaymentRefundRequests.Create(second, refundOutgoing("30000", "잔여환급"), source));
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class)).isZero();
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).households())
			.anyMatch(h -> h.unitId().equals(unit) && h.receivable().equals("50000"));
		assertThat(service.workspace(user, property).payments())
			.anyMatch(p -> p.id().equals(source) && p.status().equals("CONFIRMED"));
		paymentRefunds.cancel(user, property, second);
		paymentRefunds.cancel(user, property, first);
		assertThat(jdbc.queryForObject("select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
			.isEqualTo("50000");
		assertThat(paymentRefunds.candidates(user, property, date))
			.anyMatch(c -> c.paymentId().equals(source) && c.available().equals("50000") && c.refunded().equals("0"));
	}

	/** 이미 미납액이 있는 세대도 실제로 낸 금액을 전액 돌려줄 수 있습니다. */
	@Test
	void householdWithOutstandingBalanceCanRefundItsConfirmedReceipt() {
		UUID source = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김대표,30000"))
			.payments().getFirst().id();
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).households())
			.anyMatch(h -> h.unitId().equals(unit) && h.receivable().equals("20000"));
		assertThat(paymentRefunds.candidates(user, property, LocalDate.of(2026, 10, 15)))
			.anyMatch(c -> c.paymentId().equals(source) && c.available().equals("30000"));
		var tooMuch = new PaymentRefundRequests.Create(UUID.randomUUID(), refundOutgoing("50000", "한도 초과"), source);
		assertThatThrownBy(() -> paymentRefunds.confirm(user, property, tooMuch))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("PAYMENT_REFUND_EXCEEDS_AVAILABLE"));

		paymentRefunds.confirm(user, property,
			new PaymentRefundRequests.Create(UUID.randomUUID(), refundOutgoing("30000", "일부납부 환급"), source));

		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).households())
			.anyMatch(h -> h.unitId().equals(unit) && h.receivable().equals("50000"));
		assertThat(paymentRefunds.candidates(user, property, LocalDate.of(2026, 10, 15)))
			.noneMatch(c -> c.paymentId().equals(source));
	}

	/** 충당 취소 중 오류가 나면 환급 행·기존 충당·감사를 모두 되돌리고 같은 요청으로 복구합니다. */
	@Test
	void paidRefundRollsBackAllocationReleaseAndCanRetrySameRequest() {
		UUID source = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김대표,50000"))
			.payments().getFirst().id();
		var request = new PaymentRefundRequests.Create(UUID.randomUUID(), refundOutgoing("50000", "반환"), source);
		jdbc.execute("create function fail_payment_event() returns trigger language plpgsql as $$ begin raise exception 'test rollback'; end $$");
		jdbc.execute("create trigger fail_refund_reallocation before insert on payment_events for each row "
			+ "when (NEW.action='REFUND_ALLOCATIONS_RESET') execute function fail_payment_event()");
		assertThatThrownBy(() -> paymentRefunds.confirm(user, property, request)).isInstanceOf(DataAccessException.class);
		assertThat(count("payment_refunds")).isZero();
		assertThat(jdbc.queryForObject("select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
			.isEqualTo("50000");
		jdbc.execute("drop function fail_payment_event() cascade");
		paymentRefunds.confirm(user, property, request);
		assertThat(count("payment_refunds")).isEqualTo(1);
	}

	@Test
	void partialRefundsShareOriginalBudgetAndRejectDifferentRequestBodies() {
		UUID source = refundSource();
		UUID first = refundOutgoing("20000", "부분반환1");
		UUID request = UUID.randomUUID();
		paymentRefunds.confirm(user, property, new PaymentRefundRequests.Create(request, first, source));
		assertThat(paymentRefunds.candidates(user, property, LocalDate.of(2026, 10, 15)))
			.anyMatch(c -> c.paymentId().equals(source) && c.available().equals("30000") && c.refunded().equals("20000"));
		UUID tooMuch = refundOutgoing("40000", "초과반환");
		assertThatThrownBy(() -> paymentRefunds.confirm(user, property,
			new PaymentRefundRequests.Create(UUID.randomUUID(), tooMuch, source))).isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> paymentRefunds.confirm(user, property,
			new PaymentRefundRequests.Create(request, tooMuch, source))).isInstanceOf(BusinessException.class);
		UUID remainder = refundOutgoing("30000", "부분반환2");
		paymentRefunds.confirm(user, property, new PaymentRefundRequests.Create(UUID.randomUUID(), remainder, source));
		assertThat(count("payment_refunds")).isEqualTo(2);
		assertThat(paymentRefunds.candidates(user, property, LocalDate.of(2026, 10, 15)))
			.noneMatch(c -> c.paymentId().equals(source));
		// 저장소를 직접 호출해도 실제 출금의 다른 비용 분류와 원입금 취소는 DB에서 차단합니다.
		assertThatThrownBy(() -> jdbc.update("update payments set status='CANCELED' where id=?", source))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void concurrentRefundsCannotReturnPaidMoneyTwice() throws Exception {
		UUID source = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김대표,50000"))
			.payments().getFirst().id();
		UUID first = refundOutgoing("50000", "동시환급1");
		UUID second = refundOutgoing("50000", "동시환급2");
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Boolean>> results = new ArrayList<>();
			for (UUID outgoing : List.of(first, second)) results.add(executor.submit(() -> {
				start.await();
				try {
					paymentRefunds.confirm(user, property, new PaymentRefundRequests.Create(UUID.randomUUID(), outgoing, source));
					return true;
				} catch (BusinessException expected) { return false; }
			}));
			start.countDown();
			assertThat(List.of(results.get(0).get(15, TimeUnit.SECONDS), results.get(1).get(15, TimeUnit.SECONDS)))
				.containsExactlyInAnyOrder(true, false);
			assertThat(count("payment_refunds")).isEqualTo(1);
		} finally { executor.shutdownNow(); }
	}

	@Test
	void uploadCanClassifyRefundAndReplaySameSelection() {
		UUID source = refundSource();
		var file = csv("거래일,적요,출금액,입금액\n2026-10-15,과납반환,50000,0");
		var preview = banking.preview(user, property, file);
		UUID request = UUID.randomUUID();
		var choice = new BankingRequests.Selection(preview.rows().getFirst().id(), null, null, null,
			null, null, false, null, null, null, null, source, request);
		var selection = new BankingRequests.Import(List.of(choice));
		banking.upload(user, property, file, selection);
		banking.upload(user, property, file, selection);
		assertThat(count("payment_refunds")).isEqualTo(1);
		assertThat(count("expenses")).isZero();
		paymentRefunds.cancel(user, property, request);
		banking.upload(user, property, file, selection);
		assertThat(service.workspace(user, property).refunds()).isEmpty();
	}

	/** 실제 원본이 있는 직전 스키마를 업그레이드해도 금액·충당·원본은 보존하고 DB 자체 예산을 적용합니다. */
	@Test
	void paymentRefundMigrationPreservesSourcesAndEnforcesSharedBudget() {
		UUID source = refundSource();
		UUID first = refundOutgoing("50000", "이관환급1");
		UUID second = refundOutgoing("50000", "이관환급2");
		String schema = "refund_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema)
			.defaultSchema(schema).target("20261130075654").load().migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
					"unit_residents", "fee_templates", "fee_template_items", "billing_periods", "charges", "charge_items",
					"bank_transactions", "payments", "payment_allocations", "payment_events"))
					copyPreviousTable(schema, table);
			});
			var before = jdbc.queryForList("select * from " + schema + ".payments order by id");
			Flyway upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
				.schemas(schema).defaultSchema(schema).target("20261130083813").load();
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForList("select * from " + schema + ".payments order by id")).isEqualTo(before);
			String insert = "insert into " + schema + ".payment_refunds "
				+ "(id,property_id,payment_id,unit_id,building_id,bank_transaction_id,bank_account_id,refund_date,amount,status,created_by,created_at) "
				+ "select ?,p.property_id,p.id,p.matched_unit_id,p.cash_building_id,b.id,b.bank_account_id,b.transaction_date,b.amount,'ACTIVE',?,now() "
				+ "from " + schema + ".payments p cross join " + schema + ".bank_transactions b where p.id=? and b.id=?";
			jdbc.update(insert, UUID.randomUUID(), user, source, first);
			assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), user, source, second))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".payment_refunds", Long.class)).isEqualTo(1);

			// 이미 환급·충당이 있는 운영 스키마에서도 후속 인덱스 변경이 원본을 바꾸지 않아야 합니다.
			var allocationsBefore = jdbc.queryForList("select * from " + schema + ".payment_allocations order by id");
			Flyway historyUpgrade = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
				.schemas(schema).defaultSchema(schema).target("20261204154623").load();
			assertThat(historyUpgrade.migrate().migrationsExecuted).isEqualTo(1);
			historyUpgrade.validate();
			assertThat(jdbc.queryForList("select * from " + schema + ".payments order by id")).isEqualTo(before);
			assertThat(jdbc.queryForList("select * from " + schema + ".payment_allocations order by id"))
				.isEqualTo(allocationsBefore);
			UUID allocationId = (UUID) allocationsBefore.getFirst().get("id");
			jdbc.update("update " + schema + ".payment_allocations set status='CANCELED',canceled_by=?,canceled_at=now() where id=?",
				user, allocationId);
			String replacement = "insert into " + schema + ".payment_allocations "
				+ "(id,property_id,payment_id,charge_id,allocated_amount,status,allocated_by,allocated_at) "
				+ "select ?,property_id,payment_id,charge_id,30000,'ACTIVE',allocated_by,now() from "
				+ schema + ".payment_allocations where id=?";
			jdbc.update(replacement, UUID.randomUUID(), allocationId);
			assertThatThrownBy(() -> jdbc.update(replacement, UUID.randomUUID(), allocationId))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThat(jdbc.queryForObject("select status from " + schema + ".payment_allocations where id=?", String.class, allocationId))
				.isEqualTo("CANCELED");
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 첫 입금은 당월 청구에 충당하고 두 번째 실제 입금의 미사용 잔액을 반환 대상으로 준비합니다. */
	private UUID refundSource() {
		var ledger = service.importFile(user, property, csv("입금일,입금자명,입금액\n2026-10-06,김가족,50000\n2026-10-13,김대표,50000"));
		return ledger.payments().stream().filter(p -> p.date().equals(LocalDate.of(2026, 10, 13))).findFirst().orElseThrow().id();
	}

	private UUID refundOutgoing(String amount, String payer) {
		return importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15," + payer + "," + amount + ",0"), null);
	}

	@BeforeEach
	void prepare() {
		clock.set(Instant.parse("2026-10-15T00:00:00Z"));
		user = users.saveAndFlush(User.create("관리자", null)).getId();
		jdbc.update("update users set property_creation_allowed=true where id=?", user);
		var request = RegistrationFixtures.withUnits(RegistrationFixtures.request(UUID.randomUUID(), false),
		    List.of(new UnitInput(null, "101", null, 1, "ACTIVE"), new UnitInput(null, "202", null, 2, "ACTIVE")));
		property = registration.register(user, request).response().property().id();
		removeSetupResidents(property);
		jdbc.update("update bank_accounts set bank_code='081' where property_id=?", property);
		// 수납 회귀 테스트는 운영 개시 후를 준비합니다. 도입 절차는 별도 인계 시나리오에서 실제 서비스로 검증합니다.
		jdbc.update(
		    "update properties set management_started_at=created_at,first_billing_month=date '2026-10-01' where id=?",
		    property);
		billing.generate(property, YearMonth.of(2026, 10));
		unit = jdbc.queryForObject("select id from units where property_id=? and unit_number='101'", UUID.class,
		    property);
		otherUnit = jdbc.queryForObject("select id from units where property_id=? and unit_number='202'", UUID.class,
		    property);
		charge = jdbc.queryForObject("select id from charges where property_id=? and unit_id=?", UUID.class, property,
		    unit);
		resident(unit, "김대표", true);
		resident(otherUnit, "이대표", true);
		resident(unit, "김가족", false);
	}

	@AfterEach
	void cleanup() {
		redis.execute((RedisCallback<Void>) connection -> {
			connection.serverCommands().flushDb();
			return null;
		});
		jdbc.execute("drop function if exists fail_payment_event() cascade");
		jdbc.execute("drop function if exists fail_opening_application() cascade");
		jdbc.execute(
		    "truncate payment_events,payment_allocations,payments,bank_transactions,charge_items,charges,billing_periods,"
		        + "property_registration_results,property_members,fee_template_items,fee_templates,bank_accounts,unit_residents,residents,"
		        + "units,buildings,properties,social_accounts,users cascade");
	}

	/** 기적용 연결·참조가 남은 DB에서 폐기 구조만 제거하고 실제 수납·충당·원본·감사는 보존합니다. */
	@Test
	void cleanupPayerRulesPreservesPaymentsAllocationsAndAppliedChecksums() {
		var source = service.importFile(user, property, bank("가상정리입금", "50000")).payments().getFirst();
		service.confirm(user, property, source.id(), new PaymentRequests.Confirm(unit, null, null));
		String schema = "payer_cleanup_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261025065248").load();
		previous.migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
				    "unit_residents", "fee_templates", "fee_template_items", "billing_periods", "charges", "charge_items",
				    "bank_transactions", "payments", "payment_allocations", "payment_events"))
					copyPreviousTable(schema, table);
			});
			UUID stopped = UUID.randomUUID(), active = UUID.randomUUID();
			String insert = "insert into " + schema + ".payer_match_rules "
			    + "(id,property_id,payer_name_encrypted,payer_name_hmac,unit_id,source_payment_id,valid_from,registered_by,registered_at) "
			    + "select ?,property_id,payer_name_encrypted,payer_name_hmac,matched_unit_id,id,payment_date,confirmed_by,confirmed_at "
			    + "from " + schema + ".payments where id=?";
			jdbc.update(insert, stopped, source.id());
			jdbc.update("update " + schema + ".payer_match_rules set active=false,stopped_by=registered_by,"
			    + "stopped_at=registered_at,stop_reason='MANUAL' where id=?", stopped);
			jdbc.update(insert, active, source.id());
			jdbc.update("update " + schema + ".payments set payer_match_rule_id=? where id=?", stopped, source.id());
			Map<String, List<Map<String, Object>>> snapshots = new LinkedHashMap<>();
			for (String table : List.of("payments", "payment_allocations", "payment_events", "bank_transactions", "units", "unit_residents"))
				snapshots.put(table, jdbc.queryForList("select * from " + schema + "." + table + " order by id"));
			snapshots.get("payments").forEach(row -> row.remove("payer_match_rule_id"));
			String historyQuery = "select version,checksum from " + schema + ".flyway_schema_history "
			    + "where version in ('20261025060837','20261025065248') order by version";
			var applied = jdbc.queryForList(historyQuery);
			assertThat(applied).hasSize(2);
			assertThat(jdbc.queryForObject("select checksum from " + schema
			    + ".flyway_schema_history where version='20261025060837'", Integer.class)).isEqualTo(2135699727);
			var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261025075117").load();
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForList(historyQuery)).isEqualTo(applied);
			assertThat(jdbc.queryForObject("select to_regclass(?)::text", String.class, schema + ".payer_match_rules")).isNull();
			assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where table_schema=? "
			    + "and table_name='payments' and column_name='payer_match_rule_id'", Integer.class, schema)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from pg_trigger t join pg_class c on c.oid=t.tgrelid "
			    + "join pg_namespace n on n.oid=c.relnamespace where n.nspname=? and t.tgname in "
			    + "('payments_stop_payer_rules','units_stop_payer_rules','unit_residents_stop_payer_rules','payer_match_rules_protect')",
			    Integer.class, schema)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from pg_proc p join pg_namespace n on n.oid=p.pronamespace "
			    + "where n.nspname=? and p.proname in "
			    + "('stop_payer_rules_for_payment','stop_payer_rules_for_occupancy','protect_payer_match_rule')",
			    Integer.class, schema)).isZero();
			jdbc.update("update " + schema + ".payments set updated_at=updated_at where id=?", source.id());
			for (var snapshot : snapshots.entrySet())
				assertThat(jdbc.queryForList("select * from " + schema + "." + snapshot.getKey() + " order by id"))
				    .as(snapshot.getKey()).isEqualTo(snapshot.getValue());
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 중복 제약만 제거하며 기존 업무 데이터·체크섬·세대 참조와 관리대상 경계를 보존합니다. */
	@Test
	void redundantConstraintCleanupPreservesDataAndCompositeForeignKeys() {
		var receipt = service.importFile(user, property, bank("가상제약검증", "50000")).payments().getFirst();
		service.confirm(user, property, receipt.id(), new PaymentRequests.Confirm(unit, null, null));
		UUID secondProperty = registration.register(user, RegistrationFixtures.request(UUID.randomUUID(), false))
		    .response().property().id();
		String schema = "constraint_cleanup_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261025075117").load();
		previous.migrate();
		try {
			List<String> tables = List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
			    "unit_residents", "fee_templates", "fee_template_items", "billing_periods", "charges", "charge_items",
			    "bank_transactions", "payments", "payment_allocations", "payment_events");
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : tables)
					copyPreviousTable(schema, table);
			});
			Map<String, List<Map<String, Object>>> snapshots = new LinkedHashMap<>();
			for (String table : tables)
				snapshots.put(table, jdbc.queryForList("select * from " + schema + "." + table + " order by id"));
			String history = "select version,checksum from " + schema + ".flyway_schema_history order by installed_rank";
			List<Map<String, Object>> applied = jdbc.queryForList(history);
			String constraintQuery = "select c.conname,pg_get_constraintdef(c.oid) as definition "
			    + "from pg_constraint c join pg_namespace n on n.oid=c.connamespace where n.nspname=? "
			    + "and c.conname not in ('units_property_id_id_unique','fee_template_items_fee_template_id_fkey') "
			    + "order by c.conname,c.conrelid";
			List<Map<String, Object>> keptConstraints = jdbc.queryForList(constraintQuery, schema);
			String removedQuery = "select count(*) from pg_constraint c join pg_namespace n on n.oid=c.connamespace "
			    + "where n.nspname=? and c.conname in ('units_property_id_id_unique','fee_template_items_fee_template_id_fkey')";
			assertThat(jdbc.queryForObject(removedQuery, Integer.class, schema)).isEqualTo(2);
			var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261025080504").load();
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForList(history)).containsAll(applied).hasSize(applied.size() + 1);
			assertThat(jdbc.queryForObject(removedQuery, Integer.class, schema)).isZero();
			assertThat(jdbc.queryForList(constraintQuery, schema)).isEqualTo(keptConstraints);
			assertThat(jdbc.queryForObject("select to_regclass(?)::text", String.class,
			    schema + ".units_property_id_id_unique")).isNull();
			assertThat(jdbc.queryForObject("select to_regclass(?)::text", String.class,
			    schema + ".units_property_id_unique")).isNotNull();
			for (var snapshot : snapshots.entrySet())
				assertThat(jdbc.queryForList("select * from " + schema + "." + snapshot.getKey() + " order by id"))
				    .as(snapshot.getKey()).isEqualTo(snapshot.getValue());
			// 존재하는 템플릿도 다른 관리대상의 항목으로 저장할 수 없어야 합니다.
			UUID template = jdbc.queryForObject("select id from " + schema + ".fee_templates where property_id=?",
			    UUID.class, property);
			String insert = "insert into " + schema + ".fee_template_items "
			    + "(id,fee_template_id,property_id,item_name,default_amount,sort_order,is_active,created_at,updated_at) "
			    + "values (?,?,?,'제약 검증',1,999,true,now(),now())";
			assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), template, secondProperty))
			    .isInstanceOf(DataIntegrityViolationException.class)
			    .hasStackTraceContaining("fee_template_items_property_template_fk");
			assertThat(jdbc.update(insert, UUID.randomUUID(), template, property)).isEqualTo(1);
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 명단에 없는 입금자명도 별도 등록 없이 최신 확정 이력의 세대로 업로드 즉시 확정합니다. */
	@Test
	void uploadAutomaticallyUsesLatestConfirmedPayerWithoutRegistration() {
		var source = service.importFile(user, property, bank("가상대납자", "10000")).payments().getFirst();
		service.confirm(user, property, source.id(), new PaymentRequests.Confirm(unit, null, null));
		var file = csv("입금일,입금자명,입금액\n2026-09-28,가상 대납자,50000");
		long originalPayments = count("payments");
		var preview = service.preview(user, property, file).rows().getFirst();
		assertThat(preview.unitId()).isEqualTo(unit.toString());
		assertThat(preview.reason()).isEqualTo("최근 입금자명 일치");
		assertThat(count("payments")).isEqualTo(originalPayments);
		var imported = service.importFile(user, property, file).payments().stream()
		    .filter(r -> r.amount().equals("50000")).findFirst().orElseThrow();
		assertThat(imported.status()).isEqualTo("CONFIRMED");
		assertThat(imported.unitId()).isEqualTo(unit.toString());
		assertThat(imported.payer()).isEqualTo("가상 대납자");
		assertThat(jdbc.queryForObject("select to_regclass('payer_match_rules')::text", String.class)).isNull();
		service.importFile(user, property, file);
		assertThat(count("payments")).isEqualTo(originalPayments + 1);
	}

	/** 명단·과거 이력에 없는 월별 동-호수 표기도 실제 통장 업로드에서 같은 세대로 자동 확정합니다. */
	@Test
	void monthlyUnitPatternMatchesOnBankUploadAndPreservesOriginalPayer() {
		UUID building = UUID.randomUUID();
		jdbc.update("update properties set has_buildings=true where id=?", property);
		jdbc.update("insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) "
		    + "values (?,?,'103동',0,'ACTIVE',now(),now())", building, property);
		jdbc.update("update units set building_id=?,unit_number='302' where id=?", building, unit);
		for (String payer : List.of("103-302", "103-302(9", "103-302(10")) {
			var file = bank(payer, "10000");
			var preview = banking.preview(user, property, file);
			assertThat(preview.rows()).singleElement().satisfies(row -> assertThat(row.unitId()).isEqualTo(unit.toString()));
			assertThat(count("payments")).isEqualTo(count("bank_transactions"));
			banking.upload(user, property, file, new BankingRequests.Import(List.of(
			    new BankingRequests.Selection(preview.rows().getFirst().id(), null, null, null, null))));
			var stored = service.workspace(user, property).payments().stream().filter(row -> payer.equals(row.payer()))
			    .findFirst().orElseThrow();
			assertThat(stored.unitId()).isEqualTo(unit.toString());
			assertThat(stored.status()).isEqualTo("CONFIRMED");
			assertThat(stored.payer()).isEqualTo(payer);
			assertThat(stored.allocations()).singleElement().satisfies(part -> assertThat(part.chargeId()).isEqualTo(charge));
			assertThat(banking.preview(user, property, file).duplicateCount()).isEqualTo(1);
		}
		assertThat(count("payments")).isEqualTo(3);
		assertThat(jdbc.queryForObject("select to_regclass('payer_match_rules')::text", String.class)).isNull();
		var invalid = service.importFile(user, property, bank("103-302(13", "11000")).payments().stream()
		    .filter(row -> row.payer().equals("103-302(13")).findFirst().orElseThrow();
		assertThat(invalid.status()).isEqualTo("PENDING");
		assertThat(invalid.unitId()).isEmpty();
	}

	@Test
	void latestPayerHistoryWinsOverOlderDifferentHousehold() {
		var olderFile = csv("입금일,입금자명,입금액\n2026-09-01,가상최신입금,10000");
		var older = service.importFile(user, property, olderFile).payments().getFirst();
		service.confirm(user, property, older.id(), new PaymentRequests.Confirm(unit, null, null));
		var newerFile = csv("입금일,입금자명,입금액\n2026-10-01,가상최신입금,20000");
		var preview = service.preview(user, property, newerFile).rows().getFirst();
		service.importBankRows(user, property, new BankTransactionReader().read(newerFile),
		    Map.of(preview.id(), new PaymentService.BankReceiptChoice(otherUnit, null, null)));
		var result = service.importFile(user, property, bank("가상최신입금", "30000")).payments().stream()
		    .filter(r -> r.amount().equals("30000")).findFirst().orElseThrow();
		assertThat(result.status()).isEqualTo("CONFIRMED");
		assertThat(result.unitId()).isEqualTo(otherUnit.toString());
	}

	@Test
	void latestPayerHistoryIncludesConfirmedManualReceipts() {
		UUID source = manual("10000");
		service.confirm(user, property, source, new PaymentRequests.Confirm(unit, null, null));
		jdbc.update("update residents set name='현재대표' where property_id=? and name='김대표'", property);
		var result = service.importFile(user, property, bank("김대표", "23000")).payments().stream()
		    .filter(r -> r.amount().equals("23000")).findFirst().orElseThrow();
		assertThat(result.status()).isEqualTo("CONFIRMED");
		assertThat(result.unitId()).isEqualTo(unit.toString());
	}

	@Test
	void unknownPayerRemainsPendingAndCanceledHistoryDoesNotCreateAMatch() {
		var source = service.importFile(user, property, bank("가상취소입금", "10000")).payments().getFirst();
		service.confirm(user, property, source.id(), new PaymentRequests.Confirm(unit, null, null));
		service.cancel(user, property, source.id(), "수납 취소");
		var result = service.importFile(user, property, bank("가상취소입금", "20000")).payments().stream()
		    .filter(r -> r.amount().equals("20000")).findFirst().orElseThrow();
		assertThat(result.status()).isEqualTo("PENDING");
		assertThat(result.unitId()).isEmpty();
	}

	@Test
	void importedPendingReceiptMatchesLatestHistoryOnReimportWithoutDuplication() {
		var firstFile = bank("가상재검사입금", "10000");
		var pending = service.importFile(user, property, firstFile).payments().getFirst();
		var source = service.importFile(user, property, bank("가상재검사입금", "20000")).payments().stream()
		    .filter(r -> r.amount().equals("20000")).findFirst().orElseThrow();
		service.confirm(user, property, source.id(), new PaymentRequests.Confirm(unit, null, null));
		var retry = banking.preview(user, property, firstFile);
		assertThat(retry.rows()).singleElement().satisfies(r -> assertThat(r.unitId()).isEqualTo(unit.toString()));
		banking.upload(user, property, firstFile, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(retry.rows().getFirst().id(), null, null, null, null))));
		var result = service.workspace(user, property).payments().stream()
		    .filter(r -> r.id().equals(pending.id())).findFirst().orElseThrow();
		assertThat(result.status()).isEqualTo("CONFIRMED");
		assertThat(result.unitId()).isEqualTo(unit.toString());
		assertThat(count("payments")).isEqualTo(2);
		assertThat(count("bank_transactions")).isEqualTo(2);
	}

	/** 직접 확인은 실제 잔액 출처만 바꾸며 취소·재시도 후에도 원장과 최초 잔액은 그대로입니다. */
	@Test
	void bankBalanceChecksPreserveLedgerAndCancelWithoutDeletingHistory() {
		UUID account = bankAccountSettings.read(user, property).accountId();
		var before = cashBalances.workspace(user, property, "2026-10");
		var input = new BankBalanceCheckRequests.Create(UUID.randomUUID(), account,
		    "2338114", OffsetDateTime.parse("2026-10-14T09:20:00+09:00"), "BANK_APP", "직접 확인");
		balanceChecks.create(user, property, input);
		balanceChecks.create(user, property, input);
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.accounts()).singleElement().satisfies(row -> {
			assertThat(row.balance()).isEqualTo("2338114");
			assertThat(row.confirmation().source()).isEqualTo("DIRECT_CHECK");
			assertThat(row.comparisonTimeDifferent()).isTrue();
		});
		assertThat(after.buildings()).isEqualTo(before.buildings());
		assertThat(after.entries()).isEqualTo(before.entries());
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("bank_opening_balances")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(balanceChecks.history(user, property, account).checks()).hasSize(1);
		assertThat(cashBalances.workspace(user, property, "2026-09").bankBalance()).isNull();
		assertThatThrownBy(() -> jdbc.update("update bank_balance_checks set balance_amount=1 where id=?", input.id()))
		    .isInstanceOf(DataAccessException.class);
		var cancellation = new BankBalanceCheckRequests.Cancel(UUID.randomUUID(),
		    "금액 오입력");
		balanceChecks.cancel(user, property, input.id(), cancellation);
		balanceChecks.cancel(user, property, input.id(), cancellation);
		balanceChecks.create(user, property, input);
		assertThat(balanceChecks.history(user, property, account).checks()).singleElement().satisfies(row -> {
			assertThat(row.canceledAt()).isNotNull();
			assertThat(row.amount()).isEqualTo("2338114");
			assertThat(row.cancelReason()).isEqualTo("금액 오입력");
		});
		assertThat(cashBalances.workspace(user, property, "2026-10").bankBalance()).isNull();
		assertThatThrownBy(() -> jdbc.update("delete from bank_balance_checks where id=?", input.id()))
		    .isInstanceOf(DataAccessException.class);
	}

	@Test
	void bankBalanceChecksRejectFutureForeignAccountAndChangedRetry() {
		UUID account = bankAccountSettings.read(user, property).accountId();
		var input = new BankBalanceCheckRequests.Create(UUID.randomUUID(), account,
		    "100", OffsetDateTime.parse("2026-10-14T09:20:00+09:00"), "OTHER", null);
		balanceChecks.create(user, property, input);
		assertThatThrownBy(() -> balanceChecks.create(user, property,
		    new BankBalanceCheckRequests.Create(input.id(), account, "101",
		        input.checkedAt(), "OTHER", null)))
		    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo("BANK_CHECK_CONFLICT"));
		assertThatThrownBy(() -> balanceChecks.create(user, property,
		    new BankBalanceCheckRequests.Create(UUID.randomUUID(), account, "100",
		        OffsetDateTime.now(clock).plusSeconds(1), "OTHER", null)))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("INVALID_BANK_CHECK_TIME"));
		assertThatThrownBy(() -> balanceChecks.history(user, property, UUID.randomUUID()))
		    .isInstanceOf(AuthException.class);
		assertThat(count("bank_balance_checks")).isEqualTo(1);
	}

	@AfterAll
	static void close() {
		POSTGRES.close();
	}

	/** 공통 초기 등록의 최소 명부를 치우고 수납 시나리오가 요구하는 대표·가족 명부를 아래에서 준비합니다. */
	void removeSetupResidents(UUID propertyId) {
		jdbc.update("delete from unit_residents where property_id=?", propertyId);
		jdbc.update("delete from residents where property_id=?", propertyId);
	}

	void resident(UUID unit, String name, boolean rep) {
		UUID resident = UUID.randomUUID();
		jdbc.update(
		    "insert into residents(id,property_id,name,status,created_at,updated_at) values (?,?,?,'ACTIVE',now(),now())",
		    resident, property, name);
		jdbc.update(
		    "insert into unit_residents(id,property_id,resident_id,unit_id,relation_type,status,is_household_rep,created_at,updated_at) "
		        + "values (?,?,?,?,'OTHER','ACTIVE',?,now(),now())",
		    UUID.randomUUID(), property, resident, unit, rep);
	}

	UUID manual(String amount) {
		UUID id = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(id, unit, LocalDate.of(2026, 10, 15), amount));
		return id;
	}

	PaymentRequests.Confirm confirm(String amount) {
		return new PaymentRequests.Confirm(unit, List.of(new PaymentRequests.Allocation(charge, amount)), null);
	}

	MockMultipartFile csv(String body) {
		return new MockMultipartFile("file", "은행.csv", "text/csv",
		    body.getBytes(StandardCharsets.UTF_8));
	}

	/** 기존 업무 시나리오의 금액·상대를 유지하면서 카카오 계좌에는 검증된 구분·거래금액 양식을 전달합니다. */
	private MockMultipartFile kakaoFile(MockMultipartFile source) {
		String body;
		try {
			body = new String(source.getBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		StringBuilder converted = new StringBuilder("거래일시,구분,거래금액,거래 후 잔액,거래구분,내용,메모\n");
		for (String line : body.lines().skip(1).toList()) {
			String[] cells = line.split(",", -1);
			if (cells[0].equals("거래일시"))
				continue;
			boolean expense = new BigDecimal(cells[2]).signum() > 0;
			converted.append(cells[0]).append(',').append(expense ? "출금" : "입금").append(',')
			    .append(expense ? cells[2] : cells[3]).append(',').append(cells.length > 4 ? cells[4] : "0")
			    .append(",이체,").append(cells[1]).append(",\n");
		}
		return csv(converted.toString());
	}

	MockMultipartFile bank(String payer, String amount) {
		return csv("입금일,입금자명,입금액\n2026-10-15," + payer + "," + amount);
	}

	long count(String table) {
		return jdbc.queryForObject("select count(*) from " + table, Long.class);
	}

	/** 새 초기 설정은 임시 참조를 실제 ID로 연결하고 등록·잔액·첫 부과를 한 번만 저장합니다. */
	@Test
	void registersOpeningBalancesAndManagementStartAtomicallyAndReplaysTheSameSnapshot() {
		var request = registrationOpeningRequest(true, "2026-10");
		var result = registration.register(user, request).response();
		var target = result.property().id();
		assertThat(result.managementStart().cutoffDate()).isEqualTo(LocalDate.of(2026, 9, 30));
		assertThat(opening.workspace(user, target).managementStarted()).isTrue();
		assertThat(opening.workspace(user, target).units())
		    .extracting(element -> element.receivable())
		    .containsExactlyInAnyOrder("10000", "0");
		assertThat(
		    jdbc.queryForObject("select count(*) from charges where property_id=? and charge_type='OPENING_RECEIVABLE'",
		        Long.class, target))
		    .isEqualTo(1);
		assertThat(jdbc.queryForObject(
		    "select count(*) from charges where property_id=? and charge_type<>'OPENING_RECEIVABLE'", Long.class,
		    target)).isEqualTo(1);
		assertThat(
		    jdbc.queryForObject("select count(*) from credit_applications where property_id=?", Long.class, target))
		    .isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from payments where property_id=?", Long.class, target))
		    .isZero();
		var cash = cashBalances.workspace(user, target, "2026-10");
		assertThat(cash.bankBalance()).isEqualTo("350000");
		assertThat(cash.bankAsOf()).contains("2026-09-30");
		assertThat(cash.buildings())
		    .extracting(element -> element.openingBalance())
		    .containsExactlyInAnyOrder("100000", "200000");
		assertThat(registration.register(user, request).created()).isFalse();
		assertThat(registration.getResult(user, request.requestId())).isEqualTo(result);
		assertThat(
		    jdbc.queryForObject("select count(*) from opening_balance_batches where property_id=?", Long.class, target))
		    .isEqualTo(1);
		var changed = request.openingBalances();
		var other = new RegistrationOpeningInput(changed.cutoffDate(),
		    changed.firstBillingMonth(), changed.units(),
		    List.of(new RegistrationOpeningInput.AccountOpening(0, "350001")),
		    changed.cashCutoffDate(), changed.buildings());
		var conflict = new PropertyRegistrationRequest(request.requestId(),
		    request.basicInfo(), request.buildings(), request.units(), request.bankAccounts(), request.feeItems(),
		    request.administrator(), other, request.residents());
		assertThatThrownBy(() -> registration.register(user, conflict))
		    .isInstanceOf(RegistrationException.class);
	}

	/** 동 없는 등록과 미래 첫 부과월도 저장하되 현재 월 청구나 가상 동은 만들지 않습니다. */
	@Test
	void registersWithoutBuildingsAndDefersFutureFirstBillingMonth() {
		var request = registrationOpeningRequest(false, "2026-11");
		var target = registration.register(user, request).response().property().id();
		assertThat(opening.workspace(user, target).managementStarted()).isTrue();
		assertThat(
		    jdbc.queryForObject("select count(*) from building_cash_openings where property_id=?", Long.class, target))
		    .isZero();
		assertThat(jdbc.queryForObject("select count(*) from buildings where property_id=?", Long.class, target))
		    .isZero();
		assertThat(jdbc.queryForObject("select count(*) from billing_periods where property_id=?", Long.class, target))
		    .isZero();
		assertThat(cashBalances.workspace(user, target, "2026-10").bankBalance()).isEqualTo("350000");
	}

	/** 초기 다중 통장의 각 동 보유금은 통장별로 독립 저장하며 같은 최종 등록 재시도는 중복하지 않습니다. */
	@Test
	void registrationStartsEveryAccountBuildingBalanceWithoutCombiningOwnership() {
		var base = registrationOpeningRequest(true, "2026-10");
		var old = base.openingBalances();
		var accountInputs = new ArrayList<>(base.bankAccounts());
		accountInputs.add(new PropertyRegistrationRequest.BankAccountInput("090",
		    "카카오뱅크", "3333012345678", "관리단", false, "예비비"));
		var amounts = new RegistrationOpeningInput(old.cutoffDate(),
		    old.firstBillingMonth(), old.units(),
		    List.of(new RegistrationOpeningInput.AccountOpening(0, "350000"),
		        new RegistrationOpeningInput.AccountOpening(1, "400000")),
		    old.cashCutoffDate(),
		    List.of(new RegistrationOpeningInput.BuildingOpening(0, "a", "100000"),
		        new RegistrationOpeningInput.BuildingOpening(0, "b", "200000"),
		        new RegistrationOpeningInput.BuildingOpening(1, "a", "250000"),
		        new RegistrationOpeningInput.BuildingOpening(1, "b", "150000")));
		var input = new PropertyRegistrationRequest(base.requestId(), base.basicInfo(),
		    base.buildings(), base.units(), accountInputs, base.feeItems(), base.administrator(), amounts, base.residents());
		UUID target = registration.register(user, input).response().property().id();
		registration.register(user, input);
		assertThat(jdbc.queryForObject(
		    "select count(*) from building_cash_openings where property_id=? and bank_account_id is not null",
		    Long.class, target)).isEqualTo(4);
		var balance = cashBalances.workspace(user, target, "2026-10");
		assertThat(balance.accounts()).hasSize(2);
		assertThat(balance.buildings()).extracting(row -> row.balance()).containsExactlyInAnyOrder("350000", "350000");
		assertThat(balance.bankBalance()).isEqualTo("750000");
	}

	/** 선납 충당 중 실패하면 등록·보유금·인계·성공 결과 모두 롤백하고 같은 본문으로 재시도할 수 있습니다. */
	@Test
	void rollsBackRegistrationWhenOpeningConfirmationFailsAndAllowsSameRequestRetry() {
		var request = registrationOpeningRequest(true, "2026-10");
		long propertyCount = count("properties"), cashCount = count("building_cash_openings"),
		    batchCount = count("opening_balance_batches");
		jdbc.execute(
		    "create function fail_opening_application() returns trigger language plpgsql as $$ begin raise exception 'opening failure'; end $$");
		jdbc.execute(
		    "create trigger fail_opening_application before insert on credit_applications for each row execute function fail_opening_application()");
		assertThatThrownBy(() -> registration.register(user, request))
		    .isInstanceOf(DataAccessException.class);
		assertThat(count("properties")).isEqualTo(propertyCount);
		assertThat(count("building_cash_openings")).isEqualTo(cashCount);
		assertThat(count("opening_balance_batches")).isEqualTo(batchCount);
		assertThatThrownBy(() -> registration.getResult(user, request.requestId()))
		    .isInstanceOf(RegistrationException.class);
		jdbc.execute("drop function fail_opening_application() cascade");
		assertThat(registration.register(user, request).response().managementStart()).isNotNull();
	}

	/** 기준일 이전 입금·출금도 저장하고 새 미수에 재충당하지 않으며 재시도는 원본을 중복 생성하지 않습니다. */
	@Test
	void registrationStoresBothDirectionsWithoutAddingHistoryToOpeningCashOrReceivables() throws IOException {
		var request = initialBankRegistration(false);
		UUID target = registration.register(user, request).response().property().id();
		assertThat(banking.workspace(user, target).rows().stream().filter(row -> row.expense() != null).findFirst().orElseThrow().expense().accountCode()).isEqualTo("802");
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where property_id=?", Long.class, target)).isEqualTo(2);
		assertThat(jdbc.queryForList("select direction from bank_transactions where property_id=?", String.class, target))
		    .containsExactlyInAnyOrder("INCOME", "EXPENSE");
		var ledger = service.workspace(user, target);
		assertThat(ledger.payments()).hasSize(1);
		assertThat(ledger.payments().getFirst().status()).isEqualTo("OPENING");
		assertThat(ledger.payments().getFirst().allocations()).isEmpty();
		assertThat(cashBalances.workspace(user, target, "2026-10").bankBalance()).isEqualTo("1000000");
		assertThat(jdbc.queryForObject("select sum(total_amount) from charges where property_id=?", BigDecimal.class, target))
		    .isEqualByComparingTo("20000");
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where property_id=?", Long.class, target)).isZero();
		assertThat(registration.register(user, request).created()).isFalse();
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where property_id=?", Long.class, target)).isEqualTo(2);
		assertThat(jdbc.queryForObject("select count(*) from expenses where property_id=?", Long.class, target)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select allocation_mode from expenses where property_id=?", String.class, target)).isEqualTo("PROPERTY");
		assertThat(jdbc.queryForObject("select count(*) from expense_allocations where property_id=?", Long.class, target)).isZero();
		var rows = banking.workspace(user, target).rows();
		assertThat(rows).hasSize(2);
		assertThat(rows).extracting(r -> r.status()).containsOnly("CONFIRMED");
		assertThatThrownBy(() -> service.confirm(user, target, ledger.payments().getFirst().id(),
		    new PaymentRequests.Confirm(UUID.fromString(ledger.payments().getFirst().unitId()), null, null)))
		    .isInstanceOf(BusinessException.class);
	}

	/** 수기 입출금도 함께 저장하고 기준일 이후 입금만 기존 미수와 계산 잔액에 반영합니다. */
	@Test
	void registrationStoresManualIncomeAndExpenseWithoutFabricatingBankOriginals() throws IOException {
		clock.set(Instant.parse("2026-10-16T00:00:00Z"));
		var base = initialBankRegistration(true);
		var old = base.openingBalances();
		var distribution = new RegistrationBankImport.Distribution("청소비", null, "EQUAL", false,
		    List.of(new RegistrationBankImport.Share("a", null, null, null)), "802");
		var records = List.of(
		    new RegistrationManualTransaction(UUID.randomUUID(), 0, "INCOME", LocalDate.of(2026, 10, 10), "30000", "201호", "HOUSEHOLD", 0, null, null, null),
		    new RegistrationManualTransaction(UUID.randomUUID(), 0, "EXPENSE", LocalDate.of(2026, 10, 12), "10000", "청소비", "OTHER", null, "청소비", null, distribution),
		    new RegistrationManualTransaction(UUID.randomUUID(), 0, "INCOME", LocalDate.of(2026, 10, 16), "20000", "201호", "HOUSEHOLD", 0, null, null, null));
		var values = new RegistrationOpeningInput(old.cutoffDate(), old.firstBillingMonth(), old.units(), old.accounts(),
		    old.cashCutoffDate(), old.buildings(), null, records);
		var request = new PropertyRegistrationRequest(base.requestId(), base.basicInfo(), base.buildings(), base.units(),
		    base.bankAccounts(), base.feeItems(), base.administrator(), values, base.residents());
		UUID target = registration.register(user, request).response().property().id();
		assertThat(banking.workspace(user, target).rows().stream().filter(row -> row.expense() != null).findFirst().orElseThrow().expense().accountCode()).isEqualTo("802");
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where property_id=?", Long.class, target)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from expenses where property_id=? and source_type='MANUAL'", Long.class, target)).isEqualTo(1);
		var ledger = service.workspace(user, target);
		assertThat(ledger.payments()).hasSize(2);
		assertThat(ledger.payments()).extracting(p -> p.source()).containsOnly("MANUAL");
		assertThat(ledger.payments()).extracting(p -> p.status()).containsExactlyInAnyOrder("OPENING", "CONFIRMED");
		assertThat(jdbc.queryForObject("select sum(allocated_amount) from payment_allocations where property_id=? and status='ACTIVE'", BigDecimal.class, target)).isEqualByComparingTo("20000");
		var balance = cashBalances.workspace(user, target, "2026-10");
		assertThat(balance.bankBalance()).isEqualTo("1000000");
		assertThat(balance.accounts().getFirst().calculatedBalance()).isEqualTo("1020000");
		registration.register(user, request);
		assertThat(jdbc.queryForObject("select count(*) from payments where property_id=?", Long.class, target)).isEqualTo(2);
	}

	/** 과거 출금 저장 실패 시 등록·입금·인계·성공 결과를 모두 롤백합니다. */
	@Test
	void registrationBankFailureRollsBackEveryInitialRecord() throws IOException {
		var request = initialBankRegistration(true);
		long beforeProperties = count("properties"), beforeTransactions = count("bank_transactions"), beforePayments = count("payments");
		jdbc.execute("create function fail_initial_bank_expense() returns trigger language plpgsql as $$ begin raise exception 'initial expense failure'; end $$");
		jdbc.execute("create trigger fail_initial_bank_expense before insert on expenses for each row execute function fail_initial_bank_expense()");
		try {
			assertThatThrownBy(() -> registration.register(user, request)).isInstanceOf(DataAccessException.class);
			assertThat(count("properties")).isEqualTo(beforeProperties);
			assertThat(count("bank_transactions")).isEqualTo(beforeTransactions);
			assertThat(count("payments")).isEqualTo(beforePayments);
			assertThat(jdbc.queryForObject("select count(*) from property_registration_results where request_id=?", Long.class, request.requestId())).isZero();
		} finally {
			jdbc.execute("drop function fail_initial_bank_expense() cascade");
		}
		assertThat(registration.register(user, request).created()).isTrue();
	}

	/** 최초 등록 미리보기는 계정만 검사하고 파일을 읽으며 업무 원장에는 쓰지 않습니다. */
	private PropertyRegistrationRequest initialBankRegistration(boolean hasBuildings) throws IOException {
		var base = registrationOpeningRequest(hasBuildings, "2026-11");
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-10 09:00:00,201호,0,30000,1010000\n2026-10-12 10:00:00,청소비,10000,0,1000000");
		long originals = count("bank_transactions");
		var preview = registrationImports.preview(user, "081", file);
		assertThat(count("bank_transactions")).isEqualTo(originals);
		List<RegistrationBankImport.Choice> selected = preview.rows().stream().map(row -> "INCOME".equals(row.direction())
		    ? new RegistrationBankImport.Choice(row.id(), 0, null, null, null, null, false)
		    : new RegistrationBankImport.Choice(row.id(), null, null, null,
		        new RegistrationBankImport.Distribution("청소비", null, hasBuildings ? "EQUAL" : "PROPERTY", false,
		            hasBuildings ? List.of(new RegistrationBankImport.Share("a", null, null, null)) : List.of(), "802"), null, false)).toList();
		String content = Base64.getEncoder().encodeToString(file.getBytes());
		var values = new RegistrationOpeningInput(LocalDate.of(2026, 10, 15), "2026-11",
		    List.of(new RegistrationOpeningInput.UnitOpening(hasBuildings ? "a" : null, "201", "20000", "0"),
		        new RegistrationOpeningInput.UnitOpening(hasBuildings ? "b" : null, "202", "0", "0")),
		    List.of(new RegistrationOpeningInput.AccountOpening(0, "1000000")), hasBuildings ? LocalDate.of(2026, 10, 15) : null,
		    hasBuildings ? List.of(new RegistrationOpeningInput.BuildingOpening(0, "a", "600000"),
		        new RegistrationOpeningInput.BuildingOpening(0, "b", "400000")) : List.of(),
		    List.of(new RegistrationBankImport(0, file.getOriginalFilename(), content, selected)),
		    null);
		var bank = new PropertyRegistrationRequest.BankAccountInput("081", "하나은행", "1234567890", "관리단", true);
		return new PropertyRegistrationRequest(base.requestId(), base.basicInfo(), base.buildings(), base.units(),
		    List.of(bank), base.feeItems(), base.administrator(), values, base.residents());
	}

	/** 초기 업로드의 임시 통장 위치도 한쪽 은행 원본에서 양쪽 장부를 반영하며 비용을 생성하지 않습니다. */
	@Test
	void initialRegistrationPostsOneSidedTransferToOtherRegisteredAccount() throws IOException {
		var base = registrationOpeningRequest(false, "2026-11");
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-10 09:00:00,예비비 이동,0,10000,110000");
		var preview = registrationImports.preview(user, "081", file).rows().getFirst();
		var imports = List.of(new RegistrationBankImport(0, file.getOriginalFilename(),
		    Base64.getEncoder().encodeToString(file.getBytes()), List.of(new RegistrationBankImport.Choice(
		        preview.id(), null, null, null, null, null, true, 1))));
		var opening = new RegistrationOpeningInput(LocalDate.of(2026, 9, 30), "2026-11",
		    List.of(new RegistrationOpeningInput.UnitOpening(null, "201", "0", "0"),
		        new RegistrationOpeningInput.UnitOpening(null, "202", "0", "0")),
		    List.of(new RegistrationOpeningInput.AccountOpening(0, "100000"),
		        new RegistrationOpeningInput.AccountOpening(1, "100000")), null, List.of(), imports, null);
		var request = new PropertyRegistrationRequest(base.requestId(), base.basicInfo(), base.buildings(), base.units(),
		    List.of(new PropertyRegistrationRequest.BankAccountInput("081", "하나은행", "1234567890", "관리단", true),
		        new PropertyRegistrationRequest.BankAccountInput("090", "카카오뱅크", "3333012345678", "관리단", false)),
		    base.feeItems(), base.administrator(), opening, base.residents());
		UUID registered = registration.register(user, request).response().property().id();
		var saved = banking.workspace(user, registered);
		assertThat(saved.rows()).hasSize(2).allMatch(row -> row.automaticTransfer());
		assertThat(saved.rows()).anyMatch(row -> row.sourceType().equals("TRANSFER_AUTO") && row.direction().equals("EXPENSE"));
		var balances = cashBalances.workspace(user, registered, "2026-10").accounts();
		assertThat(balances).extracting(row -> row.calculatedBalance()).containsExactlyInAnyOrder("110000", "90000");
		assertThat(jdbc.queryForObject("select count(*) from expenses where property_id=?", Long.class, registered)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from payments where property_id=?", Long.class, registered)).isZero();
		assertThat(registration.register(user, request).created()).isFalse();
	}

	/** 기존 등록 계약을 유지하며 새 초기 설정에만 명시적인 인계 정보를 덧붙입니다. */
	private PropertyRegistrationRequest registrationOpeningRequest(boolean hasBuildings,
	    String firstMonth) {
		var base = RegistrationFixtures.request(UUID.randomUUID(), hasBuildings);
		var opening = new RegistrationOpeningInput(LocalDate.of(2026, 9, 30),
		    firstMonth,
		    List.of(
		        new RegistrationOpeningInput.UnitOpening(hasBuildings ? "a" : null,
		            "201", "10000", "7000"),
		        new RegistrationOpeningInput.UnitOpening(hasBuildings ? "b" : null,
		            "202", "0", "0")),
		    List.of(new RegistrationOpeningInput.AccountOpening(0, "350000")),
		    hasBuildings ? LocalDate.of(2026, 9, 30) : null,
		    hasBuildings
		        ? List.of(new RegistrationOpeningInput.BuildingOpening("a", "100000"),
		            new RegistrationOpeningInput.BuildingOpening("b", "200000"))
		        : List.of());
		return new PropertyRegistrationRequest(base.requestId(), base.basicInfo(),
		    base.buildings(), base.units(), base.bankAccounts(), base.feeItems(),
		    new PropertyRegistrationRequest.AdministratorInput("EXTERNAL", null, null,
		        null, null),
		    opening, base.residents());
	}

	@Test
	void automaticRegistrationUsesBankMonthAndCreatesMissingBillsBeforeNewReceipts() {
		var base = registrationOpeningRequest(false, "2026-09");
		var old = base.openingBalances();
		var input = new RegistrationOpeningInput(LocalDate.of(2026, 9, 1), "2026-09", old.units(), old.accounts(),
		    null, List.of(), null, null, true);
		var request = new PropertyRegistrationRequest(base.requestId(), base.basicInfo(), base.buildings(), base.units(),
		    base.bankAccounts(), base.feeItems(), base.administrator(), input, base.residents());
		UUID target = registration.register(user, request).response().property().id();
		assertThat(opening.workspace(user, target).firstBillingMonth()).isEqualTo("2026-09");
		assertThat(jdbc.queryForList("select billing_month from billing_periods where property_id=? order by billing_month", Short.class, target))
		    .containsExactly((short) 9, (short) 10);
		assertThat(jdbc.queryForObject("select count(*) from payments where property_id=?", Long.class, target)).isZero();
		assertThat(registration.register(user, request).created()).isFalse();
		assertThat(jdbc.queryForObject("select count(*) from billing_periods where property_id=?", Long.class, target)).isEqualTo(2);
	}

	@Test
	void initialBillingPlanUsesRegistrationSettingsAndRejectsStaleConsent() {
		var account = bankAccountSettings.read(user, property).accountId();
		var input = confirmBankOpening(new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		    LocalDate.of(2026, 9, 1), "100000", 0L, "통장 시작월 정정"));
		var preview = bankBilling.preview(user, property, account, input.cutoffDate());
		assertThat(preview.missingMonths()).singleElement().satisfies(month -> {
			assertThat(month.month()).isEqualTo("2026-09");
			assertThat(month.initialSettings()).isTrue();
		});
		jdbc.update("update units set status='VACANT' where id=?", unit);
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, input))
		    .hasMessage("INITIAL_BILLING_CONFIRMATION_REQUIRED");
		assertThat(jdbc.queryForObject("select count(*) from bank_opening_balances where property_id=?", Long.class, property)).isZero();
		assertThat(count("initial_balance_changes")).isZero();
		cashBalances.saveAccountOpening(user, property, confirmBankOpening(input));
		assertThat(opening.workspace(user, property).firstBillingMonth()).isEqualTo("2026-09");
		assertThat(jdbc.queryForObject("select count(*) from billing_periods where property_id=?", Long.class, property)).isEqualTo(2);
	}

	/** 계좌 정보 정정은 보호된 번호만 바꾸고 거래·수납·잔고 원본과 계좌 ID를 유지합니다. */
	@Test
	void correctsAccountDetailsWithoutReassigningExistingCashAndRejectsStaleUpdates() {
		service.importFile(user, property, bank("김대표", "50000"));
		var before = bankAccountSettings.read(user, property);
		List<Map<String, Object>> transactionBefore = jdbc
		    .queryForList("select * from bank_transactions where property_id=?", property);
		List<Map<String, Object>> paymentsBefore = jdbc.queryForList("select * from payments where property_id=?",
		    property);
		Map<String, Object> metadataBefore = jdbc.queryForMap(
		    "select valid_from,valid_to,is_primary,status from bank_accounts where id=?", before.accountId());
		var numberBefore = jdbc.queryForObject("select account_number_encrypted from bank_accounts where id=?",
		    String.class, before.accountId());
		var request = new BankAccountSettings.Request(before.accountId(),
		    before.updatedAt(), "004", "국민은행", "000-9876-5432", "정정 예금주");
		var saved = bankAccountSettings.correct(user, property, request);
		assertThat(saved.accountId()).isEqualTo(before.accountId());
		assertThat(saved.accountNumber()).isEqualTo("00098765432");
		assertThat(saved.holderName()).isEqualTo("정정 예금주");
		assertThat(saved.updatedAt()).isAfter(before.updatedAt());
		assertThat(bankAccountSettings.read(user, property)).isEqualTo(saved);
		assertThat(bankAccountSettings.correct(user, property, request)).isEqualTo(saved);
		assertThat(jdbc.queryForList("select * from bank_transactions where property_id=?", property))
		    .isEqualTo(transactionBefore);
		assertThat(jdbc.queryForList("select * from payments where property_id=?", property)).isEqualTo(paymentsBefore);
		assertThat(jdbc.queryForMap("select valid_from,valid_to,is_primary,status from bank_accounts where id=?",
		    before.accountId())).isEqualTo(metadataBefore);
		var numberAfter = jdbc.queryForObject("select account_number_encrypted from bank_accounts where id=?",
		    String.class, before.accountId());
		assertThat(numberAfter).isNotEqualTo(numberBefore).doesNotContain("00098765432");
		var stale = new BankAccountSettings.Request(before.accountId(),
		    before.updatedAt(), "004", "국민은행", "00011112222", "다른 정정");
		assertThatThrownBy(() -> bankAccountSettings.correct(user, property, stale)).isInstanceOfSatisfying(
		    BusinessException.class, e -> assertThat(e.code()).isEqualTo("BANK_ACCOUNT_CONFLICT"));
		var next = new BankAccountSettings.Request(saved.accountId(), saved.updatedAt(),
		    "004", "국민은행", saved.accountNumber(), "최종 예금주");
		assertThat(bankAccountSettings.correct(user, property, next).holderName()).isEqualTo("최종 예금주");

	}

	/** 계좌 원문 조회와 정정은 세대·부담당자 권한으로 실행할 수 없습니다. */
	@Test
	void rejectsAccountCorrectionByResidentBeforeReadingAccountDetails() {
		var original = bankAccountSettings.read(user, property);
		jdbc.update("update property_members set role='RESIDENT' where property_id=? and user_id=?", property, user);
		var request = new BankAccountSettings.Request(original.accountId(),
		    original.updatedAt(), "004", "국민은행", "00099998888", "정정 예금주");
		assertThatThrownBy(() -> bankAccountSettings.read(user, property)).isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> bankAccountSettings.correct(user, property, request))
		    .isInstanceOf(AuthException.class);
		assertThat(
		    jdbc.queryForObject("select bank_code from bank_accounts where id=?", String.class, original.accountId()))
		    .isEqualTo(original.bankCode());
	}

	/** 신규 등록·세대 추가·스케줄은 관리 시작 확정 전에는 청구를 생성하지 않습니다. */
	UUID newHandoverTarget() {
		var request = RegistrationFixtures.withUnits(RegistrationFixtures.request(UUID.randomUUID(), false),
		    List.of(new UnitInput(null, "101", null, 1, "ACTIVE"), new UnitInput(null, "102", null, 1, "ACTIVE"),
		        new UnitInput(null, "103", null, 1, "ACTIVE"), new UnitInput(null, "104", null, 1, "ACTIVE")));
		property = registration.register(user, request).response().property().id();
		removeSetupResidents(property);
		unit = jdbc.queryForObject("select id from units where property_id=? and unit_number='101'", UUID.class,
		    property);
		otherUnit = jdbc.queryForObject("select id from units where property_id=? and unit_number='102'", UUID.class,
		    property);
		resident(unit, "인계대표", true);
		resident(otherUnit, "선납대표", true);
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=?", Long.class, property))
		    .isZero();
		assertThat(billing.generate(property, YearMonth.of(2026, 10))).isFalse();
		billing.supplementCurrentMonth(property);
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=?", Long.class, property))
		    .isZero();
		return property;
	}

	OpeningBalanceResponse draftHandover(LocalDate cutoff, String first) {
		var current = opening.workspace(user, property);
		var input = new OpeningBalanceRequest(
		    current.batch() == null ? null : current.batch().id(),
		    current.batch() == null ? null : current.batch().revision(), cutoff, first,
		    current.units().stream().map(u -> {
			    String number = jdbc.queryForObject("select unit_number from units where id=?", String.class,
			        u.unitId());
			    return new OpeningBalanceRequest.UnitInput(u.unitId(),
			        number.equals("101") ? "100000" : "0",
			        number.equals("102") ? "30000" : number.equals("103") ? "80000" : "0", null,
			        number.equals("101") ? "이전 임차인 확인 필요" : null);
		    }).toList(),
		    current.accounts().stream().map(
		        a -> new OpeningBalanceRequest.AccountInput(a.accountId(), "2000000"))
		        .toList());
		return opening.save(user, property, input);
	}

	/** 초기 정정은 확정 인계의 금액·기준일만 바꾸고 첫 부과월·실제 거래·월별 청구를 보존합니다. */
	@Test
	void correctsInitialBankBaselineWithImmutableHistoryAndLocksAtFirstMonthEnd() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 9, 30), "2026-10"));
		UUID paid = manual("5000");
		service.confirm(user, property, paid, new PaymentRequests.Confirm(unit, null, null));
		List<Map<String, Object>> receipts = jdbc.queryForList("select * from payments where property_id=? order by id", property);
		List<Map<String, Object>> allocations = jdbc.queryForList("select * from payment_allocations where property_id=? order by id", property);
		var extra = addAccount("090", "카카오뱅크", "3333012345678", "추가 통장");
		var current = opening.workspace(user, property);
		assertThat(current.accounts().stream().filter(OpeningBalanceResponse.Account::initialBalance)).hasSize(1);
		assertThat(current.accounts().stream().filter(a -> a.accountId().equals(extra.accountId())).findFirst().orElseThrow().initialBalance()).isFalse();
		List<Map<String, Object>> bills = jdbc.queryForList("select id,total_amount,due_date from charges where property_id=? and charge_type='MONTHLY' order by id", property);
		var input = new InitialBalanceCorrection.Input(UUID.randomUUID(), current.batch().revision(),
		    LocalDate.of(2026, 10, 1), "인계 기준일과 초기 통장 금액 오입력 정정",
		    current.accounts().stream().filter(OpeningBalanceResponse.Account::initialBalance).map(a -> new InitialBalanceCorrection.Account(a.accountId(), "2100000")).toList());
		var saved = opening.correctInitial(user, property, current.batch().id(), input);
		assertThat(saved.cutoffDate()).isEqualTo(input.cutoffDate());
		assertThat(saved.accounts().stream().filter(OpeningBalanceResponse.Account::initialBalance)).allMatch(a -> a.amount().equals("2100000"));
		assertThat(saved.firstBillingMonth()).isEqualTo("2026-10");
		assertThat(saved.correctionDeadline()).isEqualTo(LocalDate.of(2026, 10, 31));
		assertThat(saved.corrections()).hasSize(1);
		assertThat(saved.corrections().getFirst().details().getFirst().previousAmount()).isEqualTo("2000000");
		assertThat(saved.corrections().getFirst().changedBy()).isEqualTo(user);
		assertThat(saved.corrections().getFirst().reason()).isEqualTo(input.reason());
		assertThat(jdbc.queryForList("select id,total_amount,due_date from charges where property_id=? and charge_type='MONTHLY' order by id", property)).isEqualTo(bills);
		assertThat(jdbc.queryForList("select * from payments where property_id=? order by id", property)).isEqualTo(receipts);
		assertThat(jdbc.queryForList("select * from payment_allocations where property_id=? order by id", property)).isEqualTo(allocations);
		assertThatThrownBy(() -> opening.correctInitial(user, property, current.batch().id(),
		    new InitialBalanceCorrection.Input(UUID.randomUUID(), current.batch().revision(), input.cutoffDate(), input.reason(), input.accounts())))
		    .hasMessage("INITIAL_BALANCE_CONFLICT");
		clock.set(Instant.parse("2026-10-31T14:59:59Z"));
		assertThat(opening.workspace(user, property).initialCorrectionAllowed()).isTrue();
		clock.set(Instant.parse("2026-10-31T15:00:00Z"));
		assertThat(opening.workspace(user, property).initialCorrectionAllowed()).isFalse();
		assertThat(opening.correctInitial(user, property, current.batch().id(), input).corrections()).hasSize(1);
		assertThatThrownBy(() -> opening.correctInitial(user, property, current.batch().id(),
		    new InitialBalanceCorrection.Input(UUID.randomUUID(), saved.batch().revision(), input.cutoffDate(), input.reason(), input.accounts())))
		    .hasMessage("INITIAL_BALANCE_LOCKED");
		assertThatThrownBy(() -> jdbc.update("update initial_balance_changes set reason='changed' where id=?", input.id()))
		    .isInstanceOf(DataAccessException.class);
	}

	@Test
	void rejectsCutoffCorrectionThatWouldReclassifyRegisteredTransactions() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 10, 14), "2026-11"));
		jdbc.update("update bank_accounts set bank_code='081' where property_id=?", property);
		service.importFile(user, property, bank("새 입금", "50000"));
		var current = opening.workspace(user, property);
		var input = new InitialBalanceCorrection.Input(UUID.randomUUID(), current.batch().revision(),
		    LocalDate.of(2026, 10, 15), "기준일 정정",
		    current.accounts().stream().map(a -> new InitialBalanceCorrection.Account(a.accountId(), a.amount())).toList());
		assertThatThrownBy(() -> opening.correctInitial(user, property, current.batch().id(), input))
		    .hasMessage("INITIAL_BALANCE_TRANSACTION_CONFLICT");
		assertThat(opening.workspace(user, property).cutoffDate()).isEqualTo(current.cutoffDate());
		assertThat(opening.workspace(user, property).corrections()).isEmpty();
	}

	@Test
	void locksBuildingAndIndependentBankCorrectionsWithTheSameDeadline() {
		UUID building = UUID.randomUUID();
		jdbc.update("insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())", building, property, "초기 잔고 동");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    List.of(new BankingBalanceRequests.OpeningPart(building, "100000"))));
		var input = new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(), LocalDate.of(2026, 9, 29),
		    List.of(new BankingBalanceRequests.OpeningCorrectionPart(building, "120000", 0L)), null, "초기 동별 금액 확인");
		cashBalances.correctOpenings(user, property, input);
		assertThat(opening.workspace(user, property).corrections()).hasSize(1);
		clock.set(Instant.parse("2026-10-31T15:00:00Z"));
		cashBalances.correctOpenings(user, property, input);
		assertThatThrownBy(() -> cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(), input.cutoffDate(),
		        List.of(new BankingBalanceRequests.OpeningCorrectionPart(building, "130000", 1L)), null, "재정정")))
		    .hasMessage("INITIAL_BALANCE_LOCKED");
		UUID account = jdbc.queryForObject("select id from bank_accounts where property_id=? and is_primary", UUID.class, property);
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account, LocalDate.of(2026, 9, 30), "100000", 0L, "통장 정정")))
		    .hasMessage("INITIAL_BALANCE_LOCKED");
	}

	/** 이전 스키마의 인계·통장 금액은 정정 이력 테이블 추가로 보정하거나 복제하지 않습니다. */
	@Test
	void initialCorrectionMigrationPreservesExistingBaselines() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 9, 30), "2026-10"));
		String schema = "initial_correction_" + UUID.randomUUID().toString().replace("-", "");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema).defaultSchema(schema)
		    .target("20261025080504").load().migrate();
		for (String table : List.of("users", "properties", "buildings", "bank_accounts", "opening_balance_batches", "bank_opening_balances"))
			copyPreviousTable(schema, table);
		List<Map<String, Object>> before = jdbc.queryForList("select * from " + schema + ".bank_opening_balances order by id");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema).defaultSchema(schema)
		    .load().migrate();
		assertThat(jdbc.queryForList("select * from " + schema + ".bank_opening_balances order by id")).isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".initial_balance_changes", Long.class)).isZero();
		jdbc.execute("drop schema " + schema + " cascade");
	}

	void confirmHandover(OpeningBalanceResponse draft) {
		opening.confirm(user, property, draft.batch().id(), draft.batch().revision());
	}

	BigDecimal due(UUID target) {
		return jdbc.queryForObject("select coalesce(sum(c.total_amount"
		    + "-(select coalesce(sum(a.allocated_amount),0) from payment_allocations a where a.charge_id=c.id and a.status='ACTIVE')"
		    + "-(select coalesce(sum(a.amount),0) from credit_applications a where a.charge_id=c.id and a.status='ACTIVE')),0)"
		    + " from charges c where c.property_id=? and c.unit_id=? and c.status='ISSUED' and c.total_amount>0",
		    BigDecimal.class, property, target);
	}

	/** 미지원 은행도 공통 양식의 미리보기·선택 저장·재시도에 기존 원자성·중복 기준을 적용합니다. */
	@Test
	void commonBankTemplateImportsUnsupportedBankAndDeduplicatesAcrossFormats() throws Exception {
		UUID account = jdbc.queryForObject("select id from bank_accounts where property_id=?", UUID.class, property);
		jdbc.update("update bank_accounts set bank_code='032' where id=?", account);
		MockMultipartFile file;
		try (var workbook = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("은행거래_업로드");
			List<List<String>> values = List.of(
			    List.of("거래일", "거래시간", "입금자·거래내용", "입금액", "출금액", "거래 후 잔액", "메모"),
			    List.of("2026-10-15", "08:00:00", "김대표", "50000", "", "150000", "관리비"),
			    List.of("2026-10-15", "09:00:00", "전기료", "", "32000", "118000", "공용 전기료"));
			for (int index = 0; index < values.size(); index++) {
				var row = sheet.createRow(index);
				for (int column = 0; column < values.get(index).size(); column++)
					row.createCell(column).setCellValue(values.get(index).get(column));
			}
			workbook.write(bytes);
			file = new MockMultipartFile("file", "공통양식.xlsx", "application/octet-stream", bytes.toByteArray());
		}
		assertThatThrownBy(() -> new BankTransactionReader().readAll(file, "032")).hasMessage("BANK_IMPORT_UNSUPPORTED");
		var preview = banking.preview(user, property, file, account);
		assertThat(preview.rows()).hasSize(2);
		assertThat(preview.rows().getFirst().unitId()).isEqualTo(unit.toString());
		assertThat(count("bank_transactions")).isZero();
		var selection = new BankingRequests.Import(preview.rows().stream()
		    .map(row -> new BankingRequests.Selection(row.id(), null, null, null, null)).toList(), account);
		banking.upload(user, property, file, selection);
		banking.upload(user, property, file, selection);
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertThat(count("payments")).isEqualTo(1);
		assertThat(banking.preview(user, property, file, account).duplicateCount()).isEqualTo(2);
		// 동일 거래를 은행 원본으로 옮겨도 기존 원본을 한 번만 반영합니다.
		jdbc.update("update bank_accounts set bank_code='081' where id=?", account);
		var bankFile = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,150000\n2026-10-15 09:00:00,전기료,32000,0,118000");
		assertThat(banking.preview(user, property, bankFile, account).duplicateCount()).isEqualTo(2);
	}

	/** 입출금을 함께 가져와도 원본은 한 건씩 남고 전기료는 외부 부담을 포함해 정확히 배분됩니다. */
	@Test
	void bankingImportsSelectedDirectionsWithExternalQuarterAllocationAndRetry() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,?,'ACTIVE',now(),now())",
		    first, property, "102동", 0);
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,?,'ACTIVE',now(),now())",
		    second, property, "103동", 1);
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,500000\n2026-10-15 09:00:00,07전기요금,182660,0,317340\n2026-10-15 10:00:00,청소,160000,0,157340");
		var preview = banking.preview(user, property, file);
		assertThat(preview.rows()).hasSize(3);
		assertThat(count("bank_transactions")).isZero();
		var income = preview.rows().get(0);
		var power = preview.rows().get(1);
		var expense = new BankingRequests.Expense("전기료", null, "RATIO", true,
		    List.of(new BankingRequests.Allocation(first, null, null, "25"),
		        new BankingRequests.Allocation(second, null, null, "25"),
		        new BankingRequests.Allocation(null, "외부 101동", null, "50")));
		var selected = new BankingRequests.Import(
		    List.of(new BankingRequests.Selection(income.id(), null, null, null, null),
		        new BankingRequests.Selection(power.id(), null, null, null, expense)));
		var saved = banking.upload(user, property, file, selected);
		assertThat(saved.rows()).hasSize(2);
		assertThat(count("payments")).isEqualTo(1);
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(
		    saved.rows().stream().filter(r -> r.expense() != null).findFirst().orElseThrow().expense().allocations())
		    .extracting(allocation -> allocation.amount())
		    .containsExactly("45665", "45665", "91330");
		assertThat(saved.rules()).hasSize(1);
		assertThat(saved.rules().getFirst().category()).isEqualTo("전기료");
		assertThat(service.workspace(user, property).payments().getFirst().status()).isEqualTo("CONFIRMED");
		banking.upload(user, property, file, selected);
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertThat(count("expenses")).isEqualTo(1);
		var again = banking.preview(user, property, file);
		assertThat(again.rows()).hasSize(1);
		assertThat(again.duplicateCount()).isEqualTo(2);
		assertThat(jdbc.queryForObject("select category_encrypted from expenses", String.class)).doesNotContain("전기료");
		assertThatThrownBy(
		    () -> jdbc.update("update expense_allocations set allocated_amount=1 where building_id=?", first))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("delete from expense_allocations where building_id=?", first))
		    .isInstanceOf(DataAccessException.class);
	}

	/** 시작 보유금·실제 입금·1/4 지출·부분 회수와 취소를 실제 PostgreSQL에서 함께 검증합니다. */
	@Test
	void buildingBalancesKeepCashSnapshotsAndRecoverExternalSharesWithoutDoubleCounting() {
		// 이 시나리오는 7월부터 사용한 기존 통장의 9월 말 잔고로 과거 월을 역산합니다.
		jdbc.update("update bank_accounts set valid_from=date '2026-07-01' where property_id=?", property);
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		jdbc.update("update units set building_id=? where id=?", first, unit);
		var setup = new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    List.of(new BankingBalanceRequests.OpeningPart(first, "600000"),
		        new BankingBalanceRequests.OpeningPart(second, "300000")));
		cashBalances.saveOpenings(user, property, setup);
		cashBalances.saveOpenings(user, property, setup);
		assertThat(count("building_cash_openings")).isEqualTo(2);
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,950000\n2026-10-15 09:00:00,07전기요금,182660,0,767340");
		var preview = banking.preview(user, property, file);
		var power = new BankingRequests.Expense("전기료", null, "RATIO", false,
		    List.of(new BankingRequests.Allocation(first, null, null, "25"),
		        new BankingRequests.Allocation(second, null, null, "25"),
		        new BankingRequests.Allocation(null, "외부 101동", null, "50")));
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        preview.rows().stream().map(r -> new BankingRequests.Selection(r.id(),
		            null, null, null, r.direction().equals("EXPENSE") ? power : null)).toList()));
		jdbc.update("update units set building_id=? where id=?", second, unit);
		var before = cashBalances.workspace(user, property, "2026-10");
		assertThat(before.buildings().stream().filter(b -> b.id().equals(first)).findFirst().orElseThrow().balance())
		    .isEqualTo("604335");
		assertThat(before.buildings().stream().filter(b -> b.id().equals(second)).findFirst().orElseThrow().balance())
		    .isEqualTo("254335");
		assertThat(before.bankBalance()).isEqualTo("767340");
		assertThat(before.externals()).singleElement().satisfies(e -> assertThat(e.remaining()).isEqualTo("91330"));
		// 기준일 당일 지출은 기준 잔고에 포함됩니다. 이전 월은 이 거래를 되돌리고 미래 은행 잔고를 가져오지 않습니다.
		var earlierFile = csv("거래일시,적요,출금액,입금액,잔액\n2026-09-30 10:00:00,청소,10000,0,900000");
		var earlierPreview = banking.preview(user, property, earlierFile);
		var earlierExpense = new BankingRequests.Expense("청소", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(first, null, null, null)));
		banking.upload(user, property, earlierFile,
		    new BankingRequests.Import(earlierPreview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(), null, null, null,
		            earlierExpense))
		        .toList()));
		var september = cashBalances.workspace(user, property, "2026-09");
		var septemberFirst = september.buildings().stream().filter(b -> b.id().equals(first)).findFirst().orElseThrow();
		assertThat(septemberFirst.startBalance()).isEqualTo("610000");
		assertThat(septemberFirst.balance()).isEqualTo("600000");
		assertThat(septemberFirst.expense()).isEqualTo("10000");
		assertThat(september.entries()).hasSize(1);
		assertThat(september.bankBalance()).isEqualTo("900000");
		var august = cashBalances.workspace(user, property, "2026-08");
		assertThat(august.buildings().stream().filter(b -> b.id().equals(first)).findFirst().orElseThrow().balance())
		    .isEqualTo("610000");
		assertThat(august.bankBalance()).isNull();
		assertThat(august.entries()).isEmpty();
		// 이미 기록된 귀속 동은 세대가 이동해도 유지하며 확인 목록에 다시 나타나지 않습니다.
		var household = jdbc.queryForObject(
		    "select id from payments where property_id=? and receipt_type='HOUSEHOLD' and cash_building_id is not null limit 1",
		    UUID.class, property);
		assertThat(jdbc.queryForObject("select cash_building_id from payments where id=?", UUID.class, household))
		    .isEqualTo(first);
		assertThat(cashBalances.workspace(user, property, "2026-10").incomes())
		    .noneMatch(i -> i.id().equals(household));
		var repayment = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 10:00:00,외부 전기료 반환,0,40000,807340");
		var imported = service.importFile(user, property, repayment).payments().stream()
		    .filter(p -> p.payer().equals("외부 전기료 반환")).findFirst().orElseThrow();
		service.confirmOtherIncome(user, property, imported.id(), new PaymentRequests.OtherIncome("외부 부담금", null));
		UUID external = before.externals().getFirst().id(), linkId = UUID.randomUUID();
		var link = new BankingBalanceRequests.Settlement(linkId, external, imported.id(),
		    "30000");
		// 입금 연결 없이도 외부 지급 건을 정산에서 제외하고 복원합니다. 통장·부담액·회수 이력은 바꾸지 않습니다.
		var exclude = new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(),
		    external, true, 0L);
		List<Map<String, Object>> originalBank = jdbc.queryForList("select * from bank_transactions order by id");
		List<Map<String, Object>> originalParts = jdbc.queryForList("select * from expense_allocations order by id");
		cashBalances.decideSettlement(user, property, exclude);
		cashBalances.decideSettlement(user, property, exclude);
		assertThat(count("external_settlement_decisions")).isEqualTo(1);
		var excluded = cashBalances.workspace(user, property, "2026-10");
		assertThat(excluded.externals()).singleElement().satisfies(e -> {
			assertThat(e.excluded()).isTrue();
			assertThat(e.decisionRevision()).isEqualTo(1);
			assertThat(e.remaining()).isEqualTo("91330");
		});
		assertThat(excluded.buildings()).isEqualTo(before.buildings());
		assertThatThrownBy(() -> cashBalances.settle(user, property, link)).isInstanceOf(BusinessException.class)
		    .hasMessage("EXTERNAL_SETTLEMENT_EXCLUDED");
		assertThatThrownBy(() -> jdbc.update(
		    "insert into external_settlement_links(id,property_id,allocation_id,payment_id,amount,created_by,created_at) values (?,?,?,?,1,?,now())",
		    UUID.randomUUID(), property, external, imported.id(), user))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(
		    () -> cashBalances.decideSettlement(user, property,
		        new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(),
		            external, false, 0L)))
		    .isInstanceOf(BusinessException.class).hasMessage("EXTERNAL_SETTLEMENT_DECISION_CONFLICT");
		cashBalances.decideSettlement(user, property,
		    new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(), external,
		        false, 1L));
		cashBalances.decideSettlement(user, property, exclude);
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().excluded()).isFalse();
		assertThat(jdbc.queryForList("select * from bank_transactions order by id")).isEqualTo(originalBank);
		assertThat(jdbc.queryForList("select * from expense_allocations order by id")).isEqualTo(originalParts);
		assertThatThrownBy(
		    () -> jdbc.update("update external_settlement_decisions set excluded=false where id=?", exclude.id()))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> cashBalances.decideSettlement(user, UUID.randomUUID(), exclude))
		    .isInstanceOf(AuthException.class);
		cashBalances.settle(user, property, link);
		cashBalances.settle(user, property, link);
		assertThat(count("external_settlement_links")).isEqualTo(1);
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().remaining())
		    .isEqualTo("61330");
		cashBalances.decideSettlement(user, property,
		    new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(), external,
		        true, 2L));
		var partiallyRecovered = cashBalances.workspace(user, property, "2026-10").externals().getFirst();
		assertThat(partiallyRecovered.excluded()).isTrue();
		assertThat(partiallyRecovered.received()).isEqualTo("30000");
		assertThat(partiallyRecovered.recoveries()).hasSize(1);
		cashBalances.decideSettlement(user, property,
		    new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(), external,
		        false, 3L));

		assertThatThrownBy(() -> cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), external,
		        imported.id(), "15000")))
		    .isInstanceOf(BusinessException.class);
		cashBalances.settle(user, property, new BankingBalanceRequests.Settlement(
		    UUID.randomUUID(), external, imported.id(), "10000"));
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().remaining())
		    .isEqualTo("51330");
		assertThatThrownBy(() -> jdbc.update(
		    "insert into external_settlement_links(id,property_id,allocation_id,payment_id,amount,created_by,created_at) values (?,?,?,?,1,?,now())",
		    UUID.randomUUID(), property, external, imported.id(), user))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("update building_cash_openings set amount=0 where building_id=?", first))
		    .isInstanceOf(DataAccessException.class);
		service.cancel(user, property, imported.id(), "입금 분류 확인");
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().remaining())
		    .isEqualTo("91330");
		assertThat(count("external_settlement_links")).isEqualTo(2);
		assertThatThrownBy(
		    () -> cashBalances.workspace(users.saveAndFlush(User.create("다른 관리자", null)).getId(), property, "2026-10"))
		    .isInstanceOf(AuthException.class);
	}

	/** 기준일을 과거로 정정하면 새 마감 잔고에서 다시 계산하되 원본·이력과 재시도 결과를 보존합니다. */
	@Test
	void correctsCashOpeningDateAndAllBuildingAmountsWithHistoryAndStaleWriteProtection() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		jdbc.update("update units set building_id=? where id=?", first, unit);
		jdbc.update("update properties set balance_cutoff_date=date '2026-09-30' where id=?", property);
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 10, 1),
		        List.of(new BankingBalanceRequests.OpeningPart(first, "600000"),
		            new BankingBalanceRequests.OpeningPart(second, "300000"))));
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,950000\n2026-10-15 09:00:00,청소,20000,0,930000");
		var preview = banking.preview(user, property, file);
		var cleaning = new BankingRequests.Expense("청소", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(first, null, null, null)));
		banking.upload(user, property, file,
		    new BankingRequests.Import(preview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(),
		            r.direction().equals("INCOME") ? unit : null, null, null,
		            r.direction().equals("EXPENSE") ? cleaning : null))
		        .toList()));
		List<Map<String, Object>> originalBank = jdbc.queryForList("select * from bank_transactions order by id");
		List<Map<String, Object>> originalPayments = jdbc.queryForList("select * from payments order by id");
		List<BankingBalanceRequests.OpeningCorrectionPart> parts = List.of(
		    new BankingBalanceRequests.OpeningCorrectionPart(first, "500000", 0L),
		    new BankingBalanceRequests.OpeningCorrectionPart(second, "250000", 0L));
		var request = new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		    LocalDate.of(2026, 6, 30), parts);
		cashBalances.correctOpenings(user, property, request);
		cashBalances.correctOpenings(user, property, request);
		assertThat(count("building_cash_opening_changes")).isEqualTo(2);
		var corrected = cashBalances.workspace(user, property, "2026-10");
		assertThat(corrected.cutoffDate()).isEqualTo(LocalDate.of(2026, 6, 30));
		assertThat(corrected.buildings().stream().filter(b -> b.id().equals(first)).findFirst().orElseThrow())
		    .satisfies(b -> {
			    assertThat(b.openingBalance()).isEqualTo("500000");
			    assertThat(b.openingRevision()).isEqualTo(1);
			    assertThat(b.balance()).isEqualTo("530000");
		    });
		// 기준일 정정은 등록일·실제 입출금보다 앞선 월에 통장을 노출하는 사용 이력이 아닙니다.
		assertThat(cashBalances.workspace(user, property, "2026-09").buildings()).isEmpty();
		assertThat(jdbc.queryForList("select * from bank_transactions order by id")).isEqualTo(originalBank);
		assertThat(jdbc.queryForList("select * from payments order by id")).isEqualTo(originalPayments);
		assertThatThrownBy(
		    () -> cashBalances.correctOpenings(user, property,
		        new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		            request.cutoffDate(), parts)))
		    .isInstanceOf(BusinessException.class).hasMessage("CASH_OPENING_CONFLICT");
		assertThatThrownBy(() -> cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		        request.cutoffDate(), List.of(parts.getFirst()))))
		    .isInstanceOf(BusinessException.class).hasMessage("INVALID_CASH_OPENING");
		List<BankingBalanceRequests.OpeningCorrectionPart> next = List.of(
		    new BankingBalanceRequests.OpeningCorrectionPart(first, "510000", 1L),
		    new BankingBalanceRequests.OpeningCorrectionPart(second, "260000", 1L));
		assertThatThrownBy(() -> cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		        LocalDate.of(2026, 10, 16), next)))
		    .isInstanceOf(BusinessException.class).hasMessage("INVALID_CASH_OPENING_DATE");
		cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		        request.cutoffDate(), next));
		cashBalances.correctOpenings(user, property, request);
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings().stream()
		    .filter(b -> b.id().equals(first)).findFirst().orElseThrow().openingBalance()).isEqualTo("510000");
		assertThat(count("building_cash_opening_changes")).isEqualTo(4);
		assertThat(jdbc.queryForObject(
		    "select previous_cutoff_date from building_cash_opening_changes where building_id=? and previous_revision=0",
		    LocalDate.class, first)).isEqualTo(LocalDate.of(2026, 10, 1));
		assertThatThrownBy(() -> jdbc.update("update building_cash_openings set amount=0 where building_id=?", first))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("delete from building_cash_opening_changes where building_id=?", first))
		    .isInstanceOf(DataAccessException.class);
	}

	/** 과거 세대 연결 입금은 자동으로 동에 넣고 기존 스냅샷·기타 입금·은행 원본은 그대로 보존합니다. */
	@Test
	void linkedHistoricalIncomeAutomaticallyKeepsItsFirstBuildingAfterMigrationAndLaterUpdates() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		jdbc.update("update units set building_id=? where id=?", first, unit);
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,950000");
		var preview = banking.preview(user, property, file);
		banking.upload(user, property, file,
		    new BankingRequests.Import(preview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(), unit, null, null, null))
		        .toList()));
		var payment = jdbc.queryForObject(
		    "select id from payments where property_id=? and receipt_type='HOUSEHOLD' limit 1", UUID.class, property);
		String schema = "automatic_cash_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261017105017").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
		    "bank_transactions", "payments"))
			copyPreviousTable(schema, table);
		jdbc.execute("alter table " + schema + ".payments disable trigger payments_cash_building_check");
		jdbc.update("update " + schema + ".payments set cash_building_id=null where id=?", payment);
		jdbc.execute("alter table " + schema + ".payments enable trigger payments_cash_building_check");
		List<Map<String, Object>> originalBank = jdbc
		    .queryForList("select * from " + schema + ".bank_transactions order by id");
		originalBank.forEach(row -> row.put("transfer_candidate", false));
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		upgraded.migrate();
		upgraded.validate();
		assertThat(
		    jdbc.queryForObject("select cash_building_id from " + schema + ".payments where id=?", UUID.class, payment))
		    .isEqualTo(first);
		// 빈 동 스냅샷의 이후 이관도 DB가 채우고 세대 이동 뒤에는 기록한 동을 덮어쓰지 않습니다.
		jdbc.execute("alter table " + schema + ".payments disable trigger payments_cash_building_check");
		jdbc.update("update " + schema + ".payments set cash_building_id=null where id=?", payment);
		jdbc.execute("alter table " + schema + ".payments enable trigger payments_cash_building_check");
		assertThat(
		    jdbc.queryForObject("select cash_building_id from " + schema + ".payments where id=?", UUID.class, payment))
		    .isEqualTo(first);
		jdbc.update("update " + schema + ".units set building_id=? where id=?", second, unit);
		jdbc.update("update " + schema + ".payments set updated_at=updated_at where id=?", payment);
		assertThat(
		    jdbc.queryForObject("select cash_building_id from " + schema + ".payments where id=?", UUID.class, payment))
		    .isEqualTo(first);
		assertThat(jdbc.queryForList("select * from " + schema + ".bank_transactions order by id"))
		    .isEqualTo(originalBank);
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 실제 적용된 통장 Migration의 체크섬을 고정하고 보호 제약은 후속 파일로만 확장합니다. */
	@Test
	void appliedBankingMigrationKeepsChecksumAndUpgradesWithoutChangingTransactions() {
		service.importFile(user, property, bank("원본보존", "50000"));
		String schema = "banking_protection_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261017074932").load();
		previous.migrate();
		assertThat(previous.info().current().getChecksum()).isEqualTo(-1029174370);
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
		    "bank_transactions", "payments"))
			copyPreviousTable(schema, table);
		List<Map<String, Object>> originals = jdbc
		    .queryForList("select * from " + schema + ".bank_transactions order by id");
		originals.forEach(row -> row.put("transfer_candidate", false));
		List<Map<String, Object>> receipts = jdbc.queryForList("select * from " + schema + ".payments order by id");
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pending = upgraded.info().pending().length;
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pending);
		upgraded.validate();
		assertThat(jdbc.queryForObject(
		    "select checksum from " + schema + ".flyway_schema_history where version='20261017074932'", Integer.class))
		    .isEqualTo(-1029174370);
		assertThat(jdbc.queryForList("select * from " + schema + ".bank_transactions order by id"))
		    .isEqualTo(originals);
		receipts.forEach(row -> {
			row.put("auto_match_eligible", true);
			row.put("cash_building_id", null);
			row.put("manual_purpose", "MANUAL".equals(row.get("source_type")) ? "HOUSEHOLD" : null);
		});
		assertThat(jdbc.queryForList("select * from " + schema + ".payments order by id")).isEqualTo(receipts);
		assertThat(jdbc.queryForObject(
		    "select count(*) from pg_trigger t join pg_class c on c.oid=t.tgrelid join pg_namespace n on n.oid=c.relnamespace "
		        + "where n.nspname=? and t.tgname in ('expenses_immutable','expense_allocations_immutable','expense_bank_source_check')",
		    Integer.class, schema)).isEqualTo(3);
		jdbc.execute("drop schema " + schema + " cascade");
	}

	@Test
	void numericOnlyBankDescriptionRemainsReadableInBankingWorkspace() {
		service.importFile(user, property, bank("07", "50000"));
		assertThat(banking.workspace(user, property).rows()).singleElement()
		    .satisfies(r -> assertThat(r.payer()).isEqualTo("07"));
	}

	@Test
	void invalidExpenseRollsBackBothDirectionsAndRejectsOtherPropertyTarget() {
		var file = csv("거래일시,적요,출금액,입금액\n2026-10-15 08:00:00,김대표,0,50000\n2026-10-15 09:00:00,전기요금,182660,0");
		var preview = banking.preview(user, property, file);
		var expense = new BankingRequests.Expense("전기료", null, "RATIO", false,
		    List.of(new BankingRequests.Allocation(null, "102동", null, "25"),
		        new BankingRequests.Allocation(null, "103동", null, "25")));
		var selected = new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(preview.rows().get(0).id(), null, null, null,
		        null),
		    new BankingRequests.Selection(preview.rows().get(1).id(), null, null, null,
		        expense)));
		assertThatThrownBy(() -> banking.upload(user, property, file, selected)).isInstanceOf(BusinessException.class);
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
		var foreignExpense = new BankingRequests.Expense("전기료", null, "EQUAL", false,
		    List.of(
		        new BankingRequests.Allocation(UUID.randomUUID(), null, null, null)));
		assertThatThrownBy(() -> banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().get(1).id(), null,
		            null, null, foreignExpense)))))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("INVALID_EXPENSE_TARGET"));
		assertThat(count("bank_transactions")).isZero();
	}

	@Test
	void samePartyRefundDirectionsRemainDistinctAndOtherIncomeOverridesNameMatch() {
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,환불거래,30000,0,100000\n2026-10-15 09:00:35,환불거래,0,30000,130000\n2026-10-15 10:00:00,김대표,0,60000,190000");
		var preview = banking.preview(user, property, file);
		var selected = new BankingRequests.Import(
		    preview.rows().stream().map(r -> new BankingRequests.Selection(r.id(), null,
		        "김대표".equals(r.payer()) ? "수리비" : null, null, null)).toList());
		var saved = banking.upload(user, property, file, selected);
		assertThat(saved.rows()).hasSize(3);
		assertThat(saved.rows()).filteredOn(r -> "EXPENSE".equals(r.direction())).hasSize(1);
		assertThat(service.workspace(user, property).payments()).filteredOn(p -> "김대표".equals(p.payer()))
		    .allSatisfy(p -> {
			    assertThat(p.receiptType()).isEqualTo("OTHER");
			    assertThat(p.allocations()).isEmpty();
			    assertThat(p.unitId()).isEmpty();
		    });
		assertThat(banking.preview(user, property, file).duplicateCount()).isEqualTo(3);
		assertThatThrownBy(() -> banking.workspace(users.saveAndFlush(User.create("다른관리자", null)).getId(), property))
		    .isInstanceOf(AuthException.class);
	}

	@Test
	void distributesInterestIncomeWithoutDuplicatingBankOrHouseholdCashAndCanDeleteReimport() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(new BankingBalanceRequests.OpeningPart(first, "10000"),
		            new BankingBalanceRequests.OpeningPart(second, "20000"))));
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,예금이자,0,1000,31000");
		var preview = banking.preview(user, property, file);
		var split = new BankingRequests.Expense("예금이자", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(first, null, null, null),
		        new BankingRequests.Allocation(second, null, null, null)));
		var input = new BankingRequests.Import(
		    List.of(new BankingRequests.Selection(preview.rows().getFirst().id(), null,
		        "예금이자", null, null, split)));
		var saved = banking.upload(user, property, file, input);
		var original = saved.rows().getFirst();
		assertThat(original.receiptType()).isEqualTo("OTHER");
		assertThat(original.incomeAllocation().allocations()).extracting(a -> a.amount()).containsExactly("500", "500");
		banking.confirmIncomeAllocation(user, property, original.id(), split);
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("payments")).isEqualTo(1);
		assertThat(count("income_allocations")).isEqualTo(2);
		var cash = cashBalances.workspace(user, property, "2026-10");
		assertThat(cash.buildings()).extracting(b -> b.income()).containsOnly("500");
		assertThat(cash.buildings()).extracting(b -> b.balance()).containsExactlyInAnyOrder("10500", "20500");
		assertThat(cash.entries()).hasSize(2);
		assertThat(cash.incomes()).isEmpty();
		assertThat(service.workspace(user, property).payments().getFirst().allocations()).isEmpty();
		assertThatThrownBy(
		    () -> jdbc.update("update income_allocations set amount=1 where payment_id=?", original.paymentId()))
		    .isInstanceOf(DataAccessException.class);
		var changed = new BankingRequests.Expense("예금이자", null, "RATIO", false,
		    List.of(new BankingRequests.Allocation(first, null, null, "25"),
		        new BankingRequests.Allocation(second, null, null, "75")));
		assertThatThrownBy(() -> banking.confirmIncomeAllocation(user, property, original.id(), changed))
		    .isInstanceOf(BusinessException.class);
		banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(original.id())));
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(b -> b.income())
		    .containsOnly("0");
		assertThat(cashBalances.workspace(user, property, "2026-10").entries()).isEmpty();
		assertThat(count("income_allocations")).isEqualTo(2);
		var ratioInput = new BankingRequests.Import(
		    List.of(new BankingRequests.Selection(preview.rows().getFirst().id(), null,
		        "예금이자", null, null, changed)));
		var again = banking.upload(user, property, file, ratioInput).rows().getFirst();
		assertThat(again.id()).isNotEqualTo(original.id());
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(b -> b.income())
		    .containsExactlyInAnyOrder("250", "750");
		service.cancel(user, property, again.paymentId(), "분배 정정");
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(b -> b.income())
		    .containsOnly("0");
		assertThat(count("income_allocations")).isEqualTo(4);
	}

	/** 외부 정산에서 원본을 삭제할 때 다른 동의 지출도 함께 빠지고 확정 배분 이력은 보존되는지 검증합니다. */
	@Test
	void deletingExternalSourceRemovesAllBuildingCostsAndPreservesExpenseHistory() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(new BankingBalanceRequests.OpeningPart(first, "500000"),
		            new BankingBalanceRequests.OpeningPart(second, "500000"))));
		var file = csv("거래일시,적요,출금액,입금액\n2026-10-12 10:00:00,전기료,182690,0");
		var preview = banking.preview(user, property, file);
		var expense = new BankingRequests.Expense("전기료", null, "AMOUNT", false,
		    List.of(new BankingRequests.Allocation(first, null, "45672", null),
		        new BankingRequests.Allocation(second, null, "45673", null),
		        new BankingRequests.Allocation(null, "외부 101동", "91345", null)));
		var saved = banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, null, null, expense))));
		var before = cashBalances.workspace(user, property, "2026-10");
		var external = before.externals().getFirst();
		assertThat(external.transactionId()).isEqualTo(saved.rows().getFirst().id());
		assertThat(external.transactionAmount()).isEqualTo("182690");
		assertThat(external.amount()).isEqualTo("91345");
		assertThat(before.buildings()).extracting(b -> b.expense()).containsExactlyInAnyOrder("45672", "45673");
		var request = new BankingRequests.DeleteMany(List.of(external.transactionId()));
		banking.deleteMany(user, property, request);
		banking.deleteMany(user, property, request);
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.externals()).isEmpty();
		assertThat(after.entries()).isEmpty();
		assertThat(after.buildings()).extracting(b -> b.expense()).containsOnly("0");
		assertThat(after.buildings()).extracting(b -> b.balance()).containsOnly("500000");
		assertThat(banking.workspace(user, property).rows()).isEmpty();
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_allocations")).isEqualTo(3);
	}

	@Test
	void interestAllocationAndExternalRecoveryCannotUseTheSameReceiptAndDeletedExpenseReleasesRecovery() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(new BankingBalanceRequests.OpeningPart(first, "0"),
		            new BankingBalanceRequests.OpeningPart(second, "0"))));
		var file = csv(
		    "거래일시,적요,출금액,입금액\n2026-10-15 08:00:00,이자,0,1000\n2026-10-15 09:00:00,외부회수,0,500\n2026-10-15 10:00:00,전기료,1000,0");
		var preview = banking.preview(user, property, file);
		var external = new BankingRequests.Expense("전기료", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(null, "외부 101동", null, null)));
		var saved = banking.upload(user, property, file,
		    new BankingRequests.Import(preview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(), null,
		            "INCOME".equals(r.direction()) ? r.payer() : null, null,
		            "EXPENSE".equals(r.direction()) ? external : null))
		        .toList()));
		var interest = saved.rows().stream().filter(r -> r.payer().equals("이자")).findFirst().orElseThrow();
		var recovery = saved.rows().stream().filter(r -> r.payer().equals("외부회수")).findFirst().orElseThrow();
		var power = saved.rows().stream().filter(r -> r.payer().equals("전기료")).findFirst().orElseThrow();
		List<BankingRequests.Allocation> shares = List.of(
		    new BankingRequests.Allocation(first, null, null, null),
		    new BankingRequests.Allocation(second, null, null, null));
		banking.confirmIncomeAllocation(user, property, interest.id(),
		    new BankingRequests.Expense("이자", null, "EQUAL", false, shares));
		var target = cashBalances.workspace(user, property, "2026-10").externals().getFirst().id();
		assertThatThrownBy(() -> cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), target,
		        interest.paymentId(), "100")))
		    .isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> jdbc.update(
		    "insert into external_settlement_links(id,property_id,allocation_id,payment_id,amount,created_by,created_at) values (?,?,?,?,100,?,now())",
		    UUID.randomUUID(), property, target, interest.paymentId(), user))
		    .isInstanceOf(DataAccessException.class);
		cashBalances.settle(user, property, new BankingBalanceRequests.Settlement(
		    UUID.randomUUID(), target, recovery.paymentId(), "100"));
		assertThatThrownBy(() -> banking.confirmIncomeAllocation(user, property, recovery.id(),
		    new BankingRequests.Expense("외부회수", null, "EQUAL", false, shares)))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("INCOME_ALREADY_SETTLED"));
		assertThat(cashBalances.workspace(user, property, "2026-10").incomes()).singleElement()
		    .satisfies(r -> assertThat(r.available()).isEqualTo("400"));
		banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(power.id())));
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.externals()).isEmpty();
		assertThat(after.incomes()).singleElement().satisfies(r -> assertThat(r.available()).isEqualTo("500"));
		assertThat(after.buildings()).extracting(b -> b.income()).containsOnly("500");
		assertThat(count("external_settlement_links")).isEqualTo(1);
	}

	@Test
	void interestAllocationRejectsFractionalSumsForeignTargetsAndNonOtherReceiptsAtomically() {
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		for (var pair : List.of(Map.entry(first, "102동"), Map.entry(second, "103동")))
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
			    pair.getKey(), property, pair.getValue());
		var file = csv("거래일시,적요,출금액,입금액\n2026-10-15 08:00:00,예금이자,0,1001");
		var preview = banking.preview(user, property, file);
		var split = new BankingRequests.Expense("이자", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(first, null, null, null),
		        new BankingRequests.Allocation(second, null, null, null)));
		assertThatThrownBy(() -> banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, "이자", null, null, split)))))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("ALLOCATION_REMAINDER_REQUIRED"));
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		var saved = service.importFile(user, property, bank("김대표", "50000")).payments().getFirst();
		assertThatThrownBy(() -> banking.confirmIncomeAllocation(user, property, saved.bankTransactionId(), split))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("OTHER_INCOME_REQUIRED"));
	}

	@Test
	void deleteBankTransactionsCancelsReceiptsPreservesExpenseHistoryAndAllowsReimport() {
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,50000,50000\n2026-10-15 09:00:00,청소,20000,0,30000");
		var preview = banking.preview(user, property, file);
		var expense = new BankingRequests.Expense("청소", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(null, "외부", null, null)));
		var selection = new BankingRequests.Import(
		    preview.rows().stream().map(r -> new BankingRequests.Selection(r.id(), null,
		        null, null, "EXPENSE".equals(r.direction()) ? expense : null)).toList());
		var saved = banking.upload(user, property, file, selection);
		List<UUID> ids = saved.rows().stream().map(r -> r.id()).toList();
		var remove = new BankingRequests.DeleteMany(ids);
		assertThatThrownBy(() -> banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(ids.getFirst(), UUID.randomUUID()))))
		    .isInstanceOf(BusinessException.class);
		assertThat(banking.workspace(user, property).rows()).hasSize(2);
		assertThat(banking.deleteMany(user, property, remove).rows()).isEmpty();
		assertThat(service.workspace(user, property).payments()).isEmpty();
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class))
		    .isZero();
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='DELETED'", Long.class))
		    .isEqualTo(1);
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_allocations")).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where deleted_by=?", Long.class, user))
		    .isEqualTo(2);
		banking.deleteMany(user, property, remove);
		assertThat(banking.preview(user, property, file).rows()).hasSize(2);
		assertThat(banking.upload(user, property, file, selection).rows()).hasSize(2);
		// 오래된 삭제 요청을 재시도해도 새 ID로 다시 등록한 거래는 삭제하지 않습니다.
		banking.deleteMany(user, property, remove);
		assertThat(banking.workspace(user, property).rows()).hasSize(2);
		assertThat(count("bank_transactions")).isEqualTo(4);
		assertThat(count("expenses")).isEqualTo(2);
		assertThatThrownBy(() -> jdbc.update("update bank_transactions set deleted_at=null,deleted_by=null where id=?",
		    ids.getFirst())).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(
		    () -> banking.deleteMany(users.saveAndFlush(User.create("다른관리자", null)).getId(), property, remove))
		    .isInstanceOf(AuthException.class);
	}

	@Test
	void openingExamplesKeepHistoricalDebtCreditAndBankBalanceSeparateFromNewIncome() {
		newHandoverTarget();
		var draft = draftHandover(LocalDate.of(2026, 9, 30), "2026-10");
		assertThat(draft.managementStarted()).isFalse();
		confirmHandover(draft);
		assertThat(due(unit)).isEqualByComparingTo("150000");
		assertThat(due(otherUnit)).isEqualByComparingTo("20000");
		UUID third = jdbc.queryForObject("select id from units where property_id=? and unit_number='103'", UUID.class,
		    property);
		UUID fourth = jdbc.queryForObject("select id from units where property_id=? and unit_number='104'", UUID.class,
		    property);
		assertThat(due(third)).isEqualByComparingTo("0");
		assertThat(due(fourth)).isEqualByComparingTo("50000");
		var ledger = service.workspace(user, property);
		assertThat(ledger.payments()).isEmpty();
		assertThat(ledger.openingCredits()).hasSize(2);
		assertThat(ledger.charges()).filteredOn(c -> "MONTHLY".equals(c.chargeType())).hasSize(4);
		assertThat(ledger.charges()).filteredOn(c -> "OPENING_RECEIVABLE".equals(c.chargeType())).hasSize(1);
		assertThat(jdbc.queryForObject("select sum(amount) from credit_applications where property_id=?",
		    BigDecimal.class, property)).isEqualByComparingTo("80000");
		assertThat(opening.workspace(user, property).accounts().getFirst().amount()).isEqualTo("2000000");
		assertThat(jdbc.queryForObject(
		    "select responsibility_encrypted from opening_balance_items where property_id=? and unit_id=?",
		    String.class, property, unit)).doesNotContain("이전 임차인");
		confirmHandover(draft);
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=?", Long.class, property))
		    .isEqualTo(5);
	}

	@Test
	void alreadyBilledCurrentMonthStartsNextMonthAndExcludesCutoffDeposits() {
		newHandoverTarget();
		jdbc.update("update bank_accounts set bank_code='081' where property_id=?", property);
		var draft = draftHandover(LocalDate.of(2026, 10, 14), "2026-11");
		confirmHandover(draft);
		assertThat(
		    jdbc.queryForObject("select count(*) from billing_periods where property_id=?", Long.class, property))
		    .isZero();
		assertThat(due(unit)).isEqualByComparingTo("100000");
		var file = csv("입금일,입금자명,입금액\n2026-10-14,인계대표,50000\n2026-10-15,인계대표,25000");
		var preview = service.preview(user, property, file);
		assertThat(preview.duplicateCount()).isEqualTo(1);
		assertThat(preview.rows()).hasSize(1);
		service.importFile(user, property, file);
		assertThat(due(unit)).isEqualByComparingTo("75000");
		assertThat(service.workspace(user, property).payments()).hasSize(1);
		assertThatThrownBy(() -> service.manual(user, property,
		    new PaymentRequests.Manual(UUID.randomUUID(), unit, LocalDate.of(2026, 10, 14), "100")))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("PAYMENT_BEFORE_OPENING_CUTOFF"));
		clock.set(Instant.parse("2026-10-31T15:00:00Z"));
		billing.generate(property, YearMonth.of(2026, 11));
		assertThat(due(unit)).isEqualByComparingTo("125000");
		assertThat(due(otherUnit)).isEqualByComparingTo("20000");
	}

	@Test
	void initialConfirmationRollsBackAllRecordsIfCreditApplicationFails() {
		newHandoverTarget();
		var draft = draftHandover(LocalDate.of(2026, 9, 30), "2026-10");
		jdbc.execute(
		    "create function fail_opening_application() returns trigger language plpgsql as $$ begin raise exception 'opening failure'; end $$");
		jdbc.execute(
		    "create trigger fail_opening_application before insert on credit_applications for each row execute function fail_opening_application()");
		assertThatThrownBy(() -> confirmHandover(draft)).isInstanceOf(RuntimeException.class);
		assertThat(opening.workspace(user, property).batch().status()).isEqualTo("DRAFT");
		assertThat(opening.workspace(user, property).managementStarted()).isFalse();
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=?", Long.class, property))
		    .isZero();
		jdbc.execute("drop function fail_opening_application() cascade");
		confirmHandover(draft);
		assertThat(due(unit)).isEqualByComparingTo("150000");
	}

	@Test
	void openingCorrectionPreservesCanceledHistoryAndMonthlyBillsWithoutDuplicateCash() {
		newHandoverTarget();
		var draft = draftHandover(LocalDate.of(2026, 9, 30), "2026-10");
		confirmHandover(draft);
		var confirmed = opening.workspace(user, property);
		opening.cancel(user, property, confirmed.batch().id(),
		    new OpeningBalanceRequest.Cancel(confirmed.batch().revision(), "인계 금액 확인"));
		assertThat(opening.workspace(user, property).batch()).isNull();
		var next = draftHandover(LocalDate.of(2026, 9, 30), "2026-10");
		confirmHandover(next);
		assertThat(due(unit)).isEqualByComparingTo("150000");
		assertThat(due(otherUnit)).isEqualByComparingTo("20000");
		assertThat(opening.workspace(user, property).history()).hasSize(2);
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=? and charge_type='MONTHLY'",
		    Long.class, property)).isEqualTo(4);
		var id = manual("1000");
		service.confirm(user, property, id, new PaymentRequests.Confirm(unit, null, null));
		var latest = opening.workspace(user, property).batch();
		assertThatThrownBy(() -> opening.cancel(user, property, latest.id(),
		    new OpeningBalanceRequest.Cancel(latest.revision(), "재정정")))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("OPENING_ALREADY_HAS_RECEIPTS"));
	}

	@Test
	void concurrentOpeningConfirmationGeneratesOneBatchOfCharges() throws Exception {
		newHandoverTarget();
		var draft = draftHandover(LocalDate.of(2026, 9, 30), "2026-10");
		var gate = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var one = executor.submit(() -> {
				gate.await();
				confirmHandover(draft);
				return true;
			});
			var two = executor.submit(() -> {
				gate.await();
				confirmHandover(draft);
				return true;
			});
			gate.countDown();
			assertThat(one.get()).isTrue();
			assertThat(two.get()).isTrue();
		}
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=?", Long.class, property))
		    .isEqualTo(5);
		assertThat(
		    jdbc.queryForObject("select count(*) from credit_applications where property_id=?", Long.class, property))
		    .isEqualTo(2);
	}

	@Test
	void residentSignupNeedsApprovalAndRoleChangesPreserveResidentAndRepresentative() {
		UUID residentId = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		UUID joining = users.saveAndFlush(User.create("가입계정", null)).getId();
		var application = signupRequests.request(joining, property,
		    new SignupRequests.Create(unit, "신청 주민", "01012345678",
		        sharedCode(property, user), true));
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, residentId)).isNull();
		assertThatThrownBy(() -> memberManagement.workspace(joining, property)).isInstanceOf(AuthException.class);
		var pending = signupRequests.workspace(user, property).requests().getFirst();
		signupRequests.approve(user, property, application.id(),
		    new SignupRequests.Approve(residentId, pending.updatedAt()));
		memberManagement.changeResidentRole(user, property, residentId,
		    new MemberRequests.Role(
		        PropertyMemberRole.MANAGER,
		        PropertyMemberRole.RESIDENT));
		var row = service.workspace(user, property).units().stream().filter(u -> u.id().equals(unit)).findFirst()
		    .orElseThrow();
		assertThat(row.representativeId()).isEqualTo(residentId);
		assertThat(jdbc.queryForObject("select role from property_members where property_id=? and user_id=?",
		    String.class, property, joining)).isEqualTo("MANAGER");
		assertThat(memberManagement.workspace(joining, property).propertyId()).isEqualTo(property);
		memberManagement.changeResidentRole(user, property, residentId,
		    new MemberRequests.Role(
		        PropertyMemberRole.RESIDENT,
		        PropertyMemberRole.MANAGER));
		assertThat(
		    jdbc.queryForObject("select count(*) from member_role_events where property_id=?", Long.class, property))
		    .isEqualTo(3);
	}

	/** 역할 변경 뒤 일반 명부 수정이 실패하면 권한 변경과 이벤트도 같은 트랜잭션에서 되돌립니다. */
	@Test
	void roleChangesInsideResidentEditRollBackTogetherWithInvalidResidentInformation() {
		UUID residentId = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		UUID joining = users.saveAndFlush(User.create("가입 계정", null)).getId();
		var created = signupRequests.request(joining, property,
		    new SignupRequests.Create(unit, "신청 주민", "01012345678",
		        sharedCode(property, user), true));
		var pending = signupRequests.workspace(user, property).requests().getFirst();
		signupRequests.approve(user, property, created.id(),
		    new SignupRequests.Approve(residentId, pending.updatedAt()));
		var detail = residentManagement.detail(user, property, residentId);
		var invalid = new ResidentUpdateRequest("이".repeat(51), unit, "OTHER", "KEEP",
		    null, null, detail.updatedAt(), PropertyMemberRole.MANAGER,
		    PropertyMemberRole.RESIDENT);
		assertThatThrownBy(() -> residentManagement.update(user, property, residentId, invalid))
		    .isInstanceOf(IllegalArgumentException.class);
		assertThat(jdbc.queryForObject("select role from property_members where property_id=? and user_id=?",
		    String.class, property, joining)).isEqualTo("RESIDENT");
		var valid = new ResidentUpdateRequest("김대표", unit, "OTHER", "KEEP", null, null,
		    detail.updatedAt(), PropertyMemberRole.MANAGER,
		    PropertyMemberRole.RESIDENT);
		assertThat(residentManagement.update(user, property, residentId, valid).serviceRole()).isEqualTo("MANAGER");
		assertThat(
		    jdbc.queryForObject("select count(*) from member_role_events where property_id=?", Long.class, property))
		    .isEqualTo(2);
	}

	@Test
	void externalManagerInvitationExpiresAfterThirtyMinutesButSubmittedRequestCanBeApprovedLater() {
		UUID joining = users.saveAndFlush(User.create("외부관리자", null)).getId();
		var expired = memberManagement.issue(user, property, null);
		assertThat(expired.expiresAt().toInstant()).isEqualTo(clock.instant().plusSeconds(1800));
		clock.set(clock.instant().plusSeconds(1800));
		assertThatThrownBy(() -> memberManagement.claim(joining, expired.code())).isInstanceOf(BusinessException.class);
		var invite = memberManagement.issue(user, property, null);
		memberManagement.claim(joining, invite.code());
		assertThat(redis.hasKey("membership:invitation:manager:" + invite.id())).isFalse();
		clock.set(clock.instant().plusSeconds(3600));
		assertThat(memberManagement.claim(joining, invite.code()).status()).isEqualTo("REQUESTED");
		var pending = memberManagement.workspace(user, property).invitations().stream()
		    .filter(i -> i.id().equals(invite.id())).findFirst().orElseThrow();
		assertThat(pending.status()).isEqualTo("REQUESTED");
		memberManagement.approve(user, property, pending.id(), pending.revision());
		assertThat(jdbc.queryForObject("select count(*) from residents where property_id=? and user_id=?", Long.class,
		    property, joining)).isZero();
		UUID member = jdbc.queryForObject("select id from property_members where property_id=? and user_id=?",
		    UUID.class, property, joining);
		memberManagement.transfer(user, property, member,
		    PropertyMemberRole.MANAGER);
		assertThat(jdbc.queryForObject("select role from property_members where property_id=? and user_id=?",
		    String.class, property, user)).isEqualTo("MANAGER");
		assertThat(jdbc.queryForObject(
		    "select count(*) from property_members where property_id=? and role='ADMIN' and status='ACTIVE'",
		    Long.class, property)).isEqualTo(1);
		assertThat(memberManagement.workspace(user, property).propertyId()).isEqualTo(property);
		assertThat(memberManagement.workspace(joining, property).members()).hasSize(2);
	}

	/** 미리보기에서 선택한 실제 거래만 저장·자동 확정하고 제외 건은 다음 업로드에서 다시 가져올 수 있습니다. */
	@Test
	void selectedBankImportSkipsExcludedRowsAndReusesSelectionOnRetry() {
		var file = csv("입금일,입금자명,입금액\n2026-10-15,김대표,50000\n2026-10-14,미확인입금,12000\n2026-10-13,이대표,30000");
		var preview = service.preview(user, property, file);
		List<UUID> chosen = preview.rows().stream().filter(p -> !p.payer().equals("미확인입금"))
		    .map(element -> element.id()).toList();
		var selection = new PaymentRequests.BankImportSelection(chosen);
		var result = service.importFile(user, property, file, selection);
		assertThat(result.payments()).hasSize(2).allMatch(p -> p.status().equals("CONFIRMED"));
		assertThat(result.payments()).extracting(element -> element.payer()).containsExactlyInAnyOrder("김대표",
		    "이대표");
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertThat(count("payment_allocations")).isEqualTo(2);
		service.importFile(user, property, file, selection);
		assertThat(count("payments")).isEqualTo(2);
		assertThat(count("bank_transactions")).isEqualTo(2);
		var remaining = service.preview(user, property, file);
		assertThat(remaining.duplicateCount()).isEqualTo(2);
		assertThat(remaining.rows()).hasSize(1);
		assertThat(remaining.rows().getFirst().payer()).isEqualTo("미확인입금");
		var all = service.importFile(user, property, file,
		    new PaymentRequests.BankImportSelection(List.of(remaining.rows().getFirst().id())));
		assertThat(all.payments()).hasSize(3);
		assertThat(all.payments().stream().filter(p -> p.payer().equals("미확인입금")).findFirst().orElseThrow().status())
		    .isEqualTo("PENDING");
	}

	/** 빈 선택·파일에 없는 선택·미리보기 후 바뀐 금액은 전체 요청을 거부해 일부 저장이나 전체 가져오기 오작동을 막습니다. */
	@Test
	void invalidBankSelectionsNeverCreateBankOrPaymentRecords() {
		var file = bank("김대표", "50000");
		var valid = service.preview(user, property, file).rows().getFirst().id();
		for (var ids : List.of(List.<UUID>of(), List.of(valid, UUID.randomUUID())))
			assertThatThrownBy(
			    () -> service.importFile(user, property, file, new PaymentRequests.BankImportSelection(ids)))
			    .isInstanceOfSatisfying(BusinessException.class,
			        e -> assertThat(e.code()).isEqualTo("INVALID_BANK_SELECTION"));
		assertThatThrownBy(() -> service.importFile(user, property, bank("김대표", "60000"),
		    new PaymentRequests.BankImportSelection(List.of(valid)))).isInstanceOf(BusinessException.class);
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(count("payment_events")).isZero();
	}

	/** 명부 밖 실제 입금을 확정해도 세대 청구·선입금에 영향을 주지 않고 원본과 암호화 분류를 보존합니다. */
	@Test
	void otherBankIncomeIsSeparateIdempotentAndNeverAllocatedToHouseholds() {
		var file = bank("외부입금자", "93960");
		var original = service.importFile(user, property, file).payments().getFirst();
		var request = new PaymentRequests.OtherIncome("전기료", "외부 사용분");
		var result = service.confirmOtherIncome(user, property, original.id(), request);
		var income = result.payments().getFirst();
		assertThat(income.receiptType()).isEqualTo("OTHER");
		assertThat(income.status()).isEqualTo("CONFIRMED");
		assertThat(income.unitId()).isEmpty();
		assertThat(income.allocations()).isEmpty();
		assertThat(income.incomeCategory()).isEqualTo("전기료");
		assertThat(income.incomeNote()).isEqualTo("외부 사용분");
		assertThat(income.bankTransactionId()).isEqualTo(original.bankTransactionId());
		assertThat(income.payer()).isEqualTo(original.payer());
		assertThat(income.amount()).isEqualTo("93960");
		service.confirmOtherIncome(user, property, original.id(), request);
		service.confirmMatches(user, property);
		clock.set(Instant.parse("2026-11-01T00:00:00Z"));
		billing.generate(property, YearMonth.of(2026, 11));
		assertThat(count("payment_allocations")).isZero();
		assertThat(count("payments")).isEqualTo(1);
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
		assertThat(
		    jdbc.queryForObject("select income_category_encrypted from payments where id=?", String.class, income.id()))
		    .doesNotContain("전기료");
		assertThat(
		    jdbc.queryForObject("select income_note_encrypted from payments where id=?", String.class, income.id()))
		    .doesNotContain("외부 사용분");
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='OTHER_INCOME_CONFIRMED'",
		    Long.class)).isEqualTo(1);
		assertThatThrownBy(() -> service.confirmOtherIncome(user, property, original.id(),
		    new PaymentRequests.OtherIncome("이자", null))).isInstanceOf(BusinessException.class);
		assertThatThrownBy(
		    () -> service.confirm(user, property, original.id(), new PaymentRequests.Confirm(unit, null, null)))
		    .isInstanceOf(BusinessException.class);
	}

	/** 분류 취소는 최초 이력을 보존하고 같은 원본을 다시 검토하게 하며 재요청으로 초안을 늘리지 않습니다. */
	@Test
	void cancelOtherIncomeRestoresReviewDraftAndAllowsHouseholdReclassification() {
		var file = bank("외부입금자", "50000");
		var original = service.importFile(user, property, file).payments().getFirst();
		service.confirmOtherIncome(user, property, original.id(), new PaymentRequests.OtherIncome("기타", null));
		service.cancel(user, property, original.id(), "분류 정정");
		var canceled = service.cancel(user, property, original.id(), "다른 사유");
		assertThat(canceled.payments()).hasSize(2);
		var history = canceled.payments().stream().filter(p -> p.id().equals(original.id())).findFirst().orElseThrow();
		assertThat(history.status()).isEqualTo("CANCELED");
		assertThat(history.receiptType()).isEqualTo("OTHER");
		assertThat(history.incomeCategory()).isEqualTo("기타");
		assertThat(history.cancelReason()).isEqualTo("분류 정정");
		var draft = canceled.payments().stream().filter(p -> p.status().equals("PENDING")).findFirst().orElseThrow();
		assertThat(draft.receiptType()).isEqualTo("HOUSEHOLD");
		assertThat(draft.incomeCategory()).isNull();
		assertThat(draft.bankTransactionId()).isEqualTo(original.bankTransactionId());
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
		assertThat(service.confirm(user, property, draft.id(), new PaymentRequests.Confirm(unit, null, null)).payments()
		    .stream().filter(p -> p.id().equals(draft.id())).findFirst().orElseThrow().allocations()).hasSize(1);
		assertThat(count("bank_transactions")).isEqualTo(1);
	}

	/** 기타 분류도 관리자 권한·상태·원본 중복 검사를 우회할 수 없으며 감사 저장 실패 시 원자적으로 롤백합니다. */
	@Test
	void otherIncomeRejectsInvalidStatesAndRollsBackAuditFailure() {
		var original = service.importFile(user, property, bank("외부입금자", "50000")).payments().getFirst();
		var request = new PaymentRequests.OtherIncome("기타", null);
		UUID outsider = users.saveAndFlush(User.create("다른 관리자", null)).getId();
		assertThatThrownBy(() -> service.confirmOtherIncome(outsider, property, original.id(), request))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(
		    () -> service.confirmOtherIncome(user, property, original.id(), new PaymentRequests.OtherIncome(" ", null)))
		    .isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.confirmOtherIncome(user, property, manual("50000"), request))
		    .isInstanceOf(BusinessException.class);
		service.hold(user, property, original.id(), "확인 중");
		assertThatThrownBy(() -> service.confirmOtherIncome(user, property, original.id(), request))
		    .isInstanceOf(BusinessException.class);
		service.resume(user, property, original.id());
		jdbc.execute(
		    "create function fail_payment_event() returns trigger language plpgsql as $$ begin if NEW.action='OTHER_INCOME_CONFIRMED' then raise exception 'test failure';end if;return NEW;end $$");
		jdbc.execute(
		    "create trigger payment_event_failure before insert on payment_events for each row execute function fail_payment_event()");
		assertThatThrownBy(() -> service.confirmOtherIncome(user, property, original.id(), request))
		    .isInstanceOf(DataAccessException.class);
		var unchanged = service.workspace(user, property).payments().stream().filter(p -> p.id().equals(original.id()))
		    .findFirst().orElseThrow();
		assertThat(unchanged.status()).isEqualTo("PENDING");
		assertThat(unchanged.receiptType()).isEqualTo("HOUSEHOLD");
		assertThat(unchanged.incomeCategory()).isNull();
		assertThat(count("payment_allocations")).isZero();
	}

	/** DB도 기타 입금에 세대 연결·청구 충당을 허용하지 않아 SQL 우회로 수납 합계가 변하지 않습니다. */
	@Test
	void databaseRejectsHouseholdLinksAndAllocationsForOtherIncome() {
		var original = service.importFile(user, property, bank("외부입금자", "50000")).payments().getFirst();
		service.confirmOtherIncome(user, property, original.id(), new PaymentRequests.OtherIncome("기타", null));
		assertThatThrownBy(() -> jdbc.update("update payments set matched_unit_id=? where id=?", unit, original.id()))
		    .isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).execute(status -> {
			jdbc.update(
			    "insert into payment_allocations(id,property_id,payment_id,charge_id,allocated_amount,status,allocated_by,allocated_at) values (?,?,?,?,100,'ACTIVE',?,now())",
			    UUID.randomUUID(), property, original.id(), charge, user);
			return null;
		})).isInstanceOf(DataIntegrityViolationException.class);
		assertThat(count("payment_allocations")).isZero();
	}

	@Test
	void currentBillingAdditionKeepsPaidChargeAndAllocationsAndAddsOnlyNewReceivable() {
		UUID payment = manual("50000");
		service.confirm(user, property, payment, confirm("50000"));
		var original = jdbc.queryForMap("select * from charges where id=?", charge);
		var allocated = jdbc.queryForList("select * from payment_allocations order by id");
		var settings = billingSettings.settings(user, property);
		var mode = BillingMode.ALL;
		var request = new BillingSettingsRequest(settings.revisionId(), "2026-11", "긴급 수선",
		    List.of(new BillingSettingsRequest.Item(null, "기본", 50000L)), mode, List.of(), mode,
		    List.of(new BillingSettingsRequest.TemporaryItem(null, null, "수선", 100000L, null, "2026-10")), "2026-11", UUID.randomUUID());
		billingSettings.saveSettings(user, property, request);
		assertThat(jdbc.queryForMap("select * from charges where id=?", charge)).isEqualTo(original);
		assertThat(jdbc.queryForList("select * from payment_allocations order by id")).isEqualTo(allocated);
		var ledger = service.workspace(user, property);
		assertThat(ledger.charges().stream().filter(row -> row.unitId().equals(unit)).map(row -> new BigDecimal(row.amount()))
		    .reduce(BigDecimal.ZERO, (bigDecimal, argument) -> bigDecimal.add(argument))).isEqualByComparingTo("150000");
		assertThat(jdbc.queryForObject("select coalesce(sum(allocated_amount),0)::text from payment_allocations where status='ACTIVE'", String.class)).isEqualTo("50000");
		billingSettings.saveSettings(user, property, request);
		assertThat(jdbc.queryForObject("select count(*) from billing_additions", Long.class)).isEqualTo(1L);
	}

	@Test
	void realRepresentativesAndIssuedChargesAreUsedAndManualRetriesDoNotDuplicate() {
		var ledger = service.workspace(user, property);
		assertThat(ledger.units()).extracting(element -> element.representativeName()).containsExactly("김대표", "이대표");
		assertThat(ledger.units().stream().filter(u -> u.id().equals(unit)).findFirst().orElseThrow().residentNames())
		    .containsExactlyInAnyOrder("김대표", "김가족");
		assertThat(ledger.charges())
		    .allMatch(c -> c.amount().equals("50000") && c.dueDate().equals(LocalDate.of(2026, 10, 31)));
		UUID id = manual("80000");
		var input = new PaymentRequests.Manual(id, unit, LocalDate.of(2026, 10, 15), "80000");
		service.manual(user, property, input);
		var saved = service.confirm(user, property, id, confirm("50000"));
		service.confirm(user, property, id, confirm("50000"));
		var payment = saved.payments().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
		assertThat(payment.payer()).isEqualTo("김대표");
		assertThat(payment.amount()).isEqualTo("80000");
		assertThat(payment.allocations().getFirst().amount()).isEqualTo("50000");
		assertThat(count("payments")).isEqualTo(1);
		assertThat(count("payment_allocations")).isEqualTo(1);
		assertThat(jdbc.queryForObject("select payer_name_encrypted from payments where id=?", String.class, id))
		    .doesNotContain("김대표");
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='CONFIRMED'", Long.class))
		    .isEqualTo(1);
	}

	/** 실제 입금자와 세대 대표는 달라도 되며 수정한 이름과 세대 귀속을 재시도·확정 후에도 보존합니다. */
	@Test
	void manualHouseholdKeepsEnteredPayerAndRejectsChangedPayerReplay() {
		UUID id = UUID.randomUUID();
		var request = new PaymentRequests.Manual(id, unit, LocalDate.of(2026, 10, 15), "42000", null,
		    "HOUSEHOLD", "실제입금자", null, null, null);
		var saved = service.manual(user, property, request).payments().getFirst();
		assertThat(saved.payer()).isEqualTo("실제입금자");
		assertThat(saved.unitId()).isEqualTo(unit.toString());
		assertThat(saved.status()).isEqualTo("PENDING");
		assertThat(service.manual(user, property, request).payments()).hasSize(1);
		assertThatThrownBy(() -> service.manual(user, property,
		    new PaymentRequests.Manual(id, unit, request.date(), "42000", null,
		        "HOUSEHOLD", "다른입금자", null, null, null)))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("PAYMENT_REQUEST_CONFLICT"));
		var confirmed = service.confirm(user, property, id, new PaymentRequests.Confirm(unit, null, null));
		assertThat(confirmed.payments()).singleElement().satisfies(payment -> {
			assertThat(payment.payer()).isEqualTo("실제입금자");
			assertThat(payment.unitId()).isEqualTo(unit.toString());
			assertThat(payment.status()).isEqualTo("CONFIRMED");
		});
		assertThat(jdbc.queryForObject("select payer_name_encrypted from payments where id=?", String.class, id))
		    .doesNotContain("실제입금자");
	}

	@Test
	void bankImportMatchesRosterNamesAndDeduplicatesDateNameAmountAcrossFiles() {
		assertThat(service.preview(user, property, bank("김대표", "50000")).rows().getFirst().unitId())
		    .isEqualTo(unit.toString());
		assertThat(service.preview(user, property, bank("김가족", "50000")).rows().getFirst().unitId())
		    .isEqualTo(unit.toString());
		assertThat(count("payments")).isZero();
		assertThat(count("bank_transactions")).isZero();
		service.importFile(user, property, bank("김대표", "50000"));
		var different = csv("입금일,입금자명,입금액,적요\n2026-10-15,김대표,50000,다른 파일의 적요");
		assertThat(service.preview(user, property, different).duplicateCount()).isEqualTo(1);
		service.importFile(user, property, different);
		assertThat(count("payments")).isEqualTo(1);
		assertThat(count("bank_transactions")).isEqualTo(1);
		resident(otherUnit, "김대표", false);
		assertThat(service.preview(user, property, bank("김대표", "60000")).rows().getFirst().unitId()).isEmpty();
	}

	@Test
	void bankXlsPreviewImportConfirmationAndReuploadReuseOneReceipt() throws Exception {
		try (var workbook = new HSSFWorkbook();
		    var bytes = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("거래내역조회");
			sheet.createRow(0).createCell(0).setCellValue("거래내역조회");
			var header = sheet.createRow(5);
			List<String> labels = List.of("거래일시", "구분", "적요", "출금액", "입금액", "잔액", "거래점");
			for (int i = 0; i < labels.size(); i++)
				header.createCell(i).setCellValue(labels.get(i));
			for (int i = 0; i < 2; i++) {
				var row = sheet.createRow(6 + i);
				row.createCell(0).setCellValue("2026-10-15 09:12:34");
				row.createCell(2).setCellValue(i == 0 ? "김대표" : "청소비");
				row.createCell(3).setCellValue(i == 0 ? 0 : 20000);
				row.createCell(4).setCellValue(i == 0 ? 50000 : 0);
				row.createCell(5).setCellValue(i == 0 ? 150000 : 130000);
			}
			workbook.write(bytes);
			var file = new MockMultipartFile("file", "거래내역조회.xls", "application/vnd.ms-excel", bytes.toByteArray());
			var preview = service.preview(user, property, file);
			assertThat(preview.rows()).hasSize(1);
			assertThat(preview.rows().getFirst().unitId()).isEqualTo(unit.toString());
			assertThat(count("bank_transactions")).isZero();
			assertThat(count("payments")).isZero();
			var imported = service.importFile(user, property, file).payments().getFirst();
			assertThat(imported.status()).isEqualTo("CONFIRMED");
			assertThat(imported.memo()).isEqualTo("김대표");
			assertThat(count("payment_allocations")).isEqualTo(1);
			assertThat(jdbc.queryForObject("select transaction_time::text from bank_transactions", String.class))
			    .isEqualTo("09:12:34");
			assertThat(jdbc.queryForObject("select balance::text from bank_transactions", String.class))
			    .isEqualTo("150000");
			service.confirm(user, property, imported.id(), confirm("50000"));
			assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
			service.importFile(user, property, file);
			assertThat(count("bank_transactions")).isEqualTo(1);
			assertThat(count("payments")).isEqualTo(1);
			assertThat(count("payment_allocations")).isEqualTo(1);
		}
	}

	/** 동·호수 표기는 공백 차이나 마지막 호 생략에도 같은 실제 세대를 후보로 표시하며 은행 원문은 변경하지 않습니다. */
	@Test
	void buildingAndUnitPayerSuggestsExistingUnitWithoutRenamingResident() {
		UUID building = UUID.randomUUID();
		jdbc.update("update properties set has_buildings=true where id=?", property);
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,'102동',0,'ACTIVE',now(),now())",
		    building, property);
		jdbc.update("update units set building_id=?,unit_number='401' where id=?", building, unit);
		for (String payer : List.of("102동401호", "102동 401호", "102동  401호", "102동401", "102동 401")) {
			var row = service.preview(user, property, bank(payer, "50000")).rows().getFirst();
			assertThat(row.unitId()).isEqualTo(unit.toString());
			assertThat(row.reason()).isEqualTo("동·호수 일치");
			assertThat(row.payer()).isEqualTo(payer);
		}
		assertThat(service.preview(user, property, bank("102동999호", "50000")).rows().getFirst().unitId()).isEmpty();
		assertThat(service.preview(user, property, bank("김대표", "50000")).rows().getFirst().unitId())
		    .isEqualTo(unit.toString());
		var imported = service.importFile(user, property, bank("102동401호", "50000")).payments().getFirst();
		assertThat(imported.unitId()).isEqualTo(unit.toString());
		assertThat(jdbc.queryForObject("select matched_unit_id from payments where id=?", UUID.class, imported.id()))
		    .isEqualTo(unit);
		assertThat(service.workspace(user, property).units().stream().filter(u -> u.id().equals(unit)).findFirst()
		    .orElseThrow().representativeName()).isEqualTo("김대표");
	}

	/** '호'가 없는 실제 은행 표기도 조회·재매칭·새 가져오기에서 동일한 세대에 연결합니다. */
	@Test
	void missingHoMatchesExistingPendingAndAutoConfirmsNewDepositsWithoutPartialMatches() {
		var original = bank("103동501", "50000");
		var pending = service.importFile(user, property, original).payments().getFirst();
		assertThat(pending.unitId()).isEmpty();
		assertThat(pending.status()).isEqualTo("PENDING");
		UUID building = UUID.randomUUID();
		jdbc.update("update properties set has_buildings=true where id=?", property);
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,'103동',0,'ACTIVE',now(),now())",
		    building, property);
		jdbc.update("update units set building_id=?,unit_number='501' where id=?", building, unit);
		var candidate = service.workspace(user, property).payments().getFirst();
		assertThat(candidate.unitId()).isEqualTo(unit.toString());
		assertThat(candidate.reason()).isEqualTo("동·호수 일치");
		for (String payer : List.of("103동50", "103동501관리비", "103동501호호", "104동501"))
			assertThat(service.preview(user, property, bank(payer, "50000")).rows().getFirst().unitId()).isEmpty();
		var confirmed = service.confirmMatches(user, property).payments().getFirst();
		assertThat(confirmed.unitId()).isEqualTo(unit.toString());
		assertThat(confirmed.status()).isEqualTo("CONFIRMED");
		assertThat(confirmed.payer()).isEqualTo("103동501");
		var next = csv("입금일,입금자명,입금액\n2026-10-14,103동 501,50000");
		var imported = service.importFile(user, property, next);
		assertThat(imported.payments()).hasSize(2)
		    .allMatch(p -> p.status().equals("CONFIRMED") && p.unitId().equals(unit.toString()));
		assertThat(service.preview(user, property, original).duplicateCount()).isEqualTo(1);
		assertThat(service.preview(user, property, next).duplicateCount()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select sum(amount)::text from payments where status='CONFIRMED'", String.class))
		    .isEqualTo("100000");
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
	}

	/** 같은 달 여러 실제 입금은 모두 수납하며 이미 완납한 세대의 추가 입금도 전액 선입금으로 유지합니다. */
	@Test
	void repeatedDepositsAccumulateAndPrepaymentAutomaticallyPaysNextMonth() {
		var file = csv("입금일,입금자명,입금액\n2026-10-06,같은입금자,50000\n2026-10-13,같은입금자,50000");
		var imported = service.importFile(user, property, file);
		assertThat(imported.payments()).hasSize(2);
		var request = new PaymentRequests.Confirm(unit, null, null);
		for (var payment : imported.payments())
			service.confirm(user, property, payment.id(), request);
		service.confirm(user, property, imported.payments().getFirst().id(), request);
		assertThat(jdbc.queryForObject("select sum(amount)::text from payments where status='CONFIRMED'", String.class))
		    .isEqualTo("100000");
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
		assertThat(service.workspace(user, property).payments()).allMatch(p -> p.status().equals("CONFIRMED"));
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(2);
		service.importFile(user, property, file);
		assertThat(count("payments")).isEqualTo(2);
		clock.set(Instant.parse("2026-11-01T00:00:00Z"));
		assertThat(billing.generate(property, YearMonth.of(2026, 11))).isTrue();
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("100000");
		var nextCharge = service.workspace(user, property).charges().stream()
		    .filter(c -> c.unitId().equals(unit) && c.month().equals("2026-11")).findFirst().orElseThrow();
		assertThat(service.workspace(user, property).payments().stream().flatMap(p -> p.allocations().stream())
		    .filter(a -> a.chargeId().equals(nextCharge.id()))).hasSize(1);
	}

	@Test
	void matchingNamesAutoConfirmRepeatedDepositsAndNextMonthUsesAdvanceWithoutManualAction() {
		var file = csv("입금일,입금자명,입금액\n2026-10-06,김대표,50000\n2026-10-13,김가족,50000");
		assertThat(service.preview(user, property, file).rows()).allMatch(p -> p.status().equals("PENDING"));
		assertThat(count("payments")).isZero();
		var imported = service.importFile(user, property, file);
		assertThat(imported.payments()).hasSize(2)
		    .allMatch(p -> p.status().equals("CONFIRMED") && p.unitId().equals(unit.toString()));
		assertThat(jdbc.queryForObject("select sum(amount)::text from payments where status='CONFIRMED'", String.class))
		    .isEqualTo("100000");
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='AUTO_CONFIRMED'", Long.class))
		    .isEqualTo(2);
		service.importFile(user, property, file);
		assertThat(count("payments")).isEqualTo(2);
		clock.set(Instant.parse("2026-11-01T00:00:00Z"));
		billing.generate(property, YearMonth.of(2026, 11));
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("100000");
	}

	@Test
	void bulkConfirmsExistingUniqueMatchesButLeavesAmbiguousHeldAndDuplicateManualReceipts() {
		var file = csv("입금일,입금자명,입금액\n2026-10-06,새이름,50000\n2026-10-07,동명이인,50000\n2026-10-08,보류할이름,50000");
		var imported = service.importFile(user, property, file);
		var held = imported.payments().stream().filter(p -> p.payer().equals("보류할이름")).findFirst().orElseThrow();
		service.hold(user, property, held.id(), "별도 확인 필요");
		resident(unit, "새이름", false);
		resident(unit, "동명이인", false);
		resident(otherUnit, "동명이인", false);
		resident(unit, "보류할이름", false);
		var result = service.confirmMatches(user, property);
		service.confirmMatches(user, property);
		assertThat(result.payments().stream().filter(p -> p.payer().equals("새이름")).findFirst().orElseThrow().status())
		    .isEqualTo("CONFIRMED");
		assertThat(result.payments().stream().filter(p -> p.payer().equals("동명이인")).findFirst().orElseThrow().status())
		    .isEqualTo("PENDING");
		assertThat(result.payments().stream().filter(p -> p.id().equals(held.id())).findFirst().orElseThrow().status())
		    .isEqualTo("ON_HOLD");
		UUID manual = manual("50000");
		service.confirm(user, property, manual, new PaymentRequests.Confirm(unit, null, null));
		var duplicate = service.importFile(user, property, bank("김대표", "50000")).payments().stream()
		    .filter(p -> p.payer().equals("김대표") && p.source().equals("BANK_IMPORT")).findFirst().orElseThrow();
		assertThat(duplicate.status()).isEqualTo("PENDING");
		assertThat(service.confirmMatches(user, property).payments().stream().filter(p -> p.id().equals(duplicate.id()))
		    .findFirst().orElseThrow().status()).isEqualTo("PENDING");
	}

	@Test
	void cumulativeConcurrentReceiptsBothConfirmWithoutOverpayingCharge() throws Exception {
		UUID first = manual("50000"), second = manual("50000");
		var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<Boolean>> results = List.of(first, second).stream().map(id -> pool.submit(() -> {
				start.await();
				service.confirm(user, property, id, new PaymentRequests.Confirm(unit, null, null));
				return true;
			})).toList();
			start.countDown();
			for (var result : results)
				assertThat(result.get(10, TimeUnit.SECONDS)).isTrue();
		}
		assertThat(jdbc.queryForObject("select count(*) from payments where status='CONFIRMED'", Long.class))
		    .isEqualTo(2);
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
		service.cancel(user, property, first, "잘못 연결한 수납 취소");
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
		assertThat(jdbc.queryForObject("select sum(amount)::text from payments where status='CONFIRMED'", String.class))
		    .isEqualTo("50000");
	}

	@Test
	void failureDuringCumulativeApplicationRollsBackReceiptAndAllAllocations() {
		UUID id = manual("80000");
		jdbc.execute(
		    "create function fail_payment_event() returns trigger language plpgsql as $$ begin if NEW.action='CUMULATIVE_APPLIED' then raise exception 'test failure';end if;return NEW;end $$");
		jdbc.execute(
		    "create trigger payment_event_failure before insert on payment_events for each row execute function fail_payment_event()");
		assertThatThrownBy(() -> service.confirm(user, property, id, new PaymentRequests.Confirm(unit, null, null)))
		    .isInstanceOf(RuntimeException.class);
		assertThat(count("payment_allocations")).isZero();
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, id))
		    .isEqualTo("PENDING");
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='CONFIRMED'", Long.class))
		    .isZero();
	}

	@Test
	void duplicateManualLinksWithoutIncreasingReceiptsAndCancellationRestoresBankReview() {
		UUID manual = manual("50000");
		service.confirm(user, property, manual, confirm("50000"));
		var ledger = service.importFile(user, property, bank("김대표", "50000"));
		var bank = ledger.payments().stream().filter(p -> p.source().equals("BANK_IMPORT")).findFirst().orElseThrow();
		assertThatThrownBy(() -> service.confirm(user, property, bank.id(), confirm("50000")))
		    .isInstanceOf(BusinessException.class);
		var linked = service.link(user, property, bank.id(), manual);
		assertThat(linked.payments().stream().filter(p -> p.status().equals("CONFIRMED"))).hasSize(1);
		assertThat(count("payment_allocations")).isEqualTo(1);
		var canceled = service.cancel(user, property, manual, "세대 확인 정정");
		service.cancel(user, property, manual, "다른 사유");
		assertThat(
		    canceled.payments().stream().filter(p -> p.id().equals(bank.id())).findFirst().orElseThrow().status())
		    .isEqualTo("PENDING");
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class))
		    .isZero();
		assertThat(service.workspace(user, property).payments().stream().filter(p -> p.id().equals(manual)).findFirst()
		    .orElseThrow().cancelReason()).isEqualTo("세대 확인 정정");
	}

	@Test
	void holdResumeAndCancelBankKeepOriginalAndCreateOneReviewDraft() {
		var p = service.importFile(user, property, bank("확인할입금", "50000")).payments().getFirst();
		service.hold(user, property, p.id(), "입금자 확인");
		service.resume(user, property, p.id());
		service.confirm(user, property, p.id(), confirm("50000"));
		var canceled = service.cancel(user, property, p.id(), "잘못된 확정");
		service.cancel(user, property, p.id(), "재요청");
		assertThat(canceled.payments().stream().filter(row -> row.status().equals("PENDING"))).hasSize(1);
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("payments")).isEqualTo(2);
	}

	@Test
	void concurrentConfirmationsCannotExceedSameCharge() throws Exception {
		UUID first = manual("50000"), second = manual("50000");
		var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<Boolean>> results = new ArrayList<>();
			for (UUID id : List.of(first, second))
				results.add(pool.submit(() -> {
					start.await();
					try {
						service.confirm(user, property, id, confirm("50000"));
						return true;
					} catch (BusinessException exception) {
						return false;
					}
				}));
			start.countDown();
			int success = 0;
			for (var result : results)
				if (result.get(10, TimeUnit.SECONDS))
					success++;
			assertThat(success).isEqualTo(1);
		}
		assertThat(jdbc.queryForObject(
		    "select sum(allocated_amount)::text from payment_allocations where status='ACTIVE'", String.class))
		    .isEqualTo("50000");
	}

	@Test
	void confirmedReceiptUsesCancellationAndKeepsBankOriginalForReview() {
		var file = bank("김대표", "80000");
		var payment = service.importFile(user, property, file).payments().getFirst();
		assertThatThrownBy(() -> service.delete(user, property, payment.id())).isInstanceOf(BusinessException.class)
		    .extracting(e -> ((BusinessException) e).code()).isEqualTo("PAYMENT_DELETE_NOT_ALLOWED");
		assertThat(service.workspace(user, property).payments()).hasSize(1)
		    .allMatch(p -> p.status().equals("CONFIRMED"));
		var canceled = service.cancel(user, property, payment.id(), "납부 세대 확인 정정");
		assertThat(canceled.payments()).hasSize(2);
		assertThat(canceled.payments().stream().filter(p -> p.status().equals("PENDING"))).hasSize(1);
		assertThat(jdbc.queryForObject("select count(*) from payment_allocations where status='ACTIVE'", Long.class))
		    .isZero();
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
		service.confirmMatches(user, property);
		assertThat(service.workspace(user, property).payments()).noneMatch(p -> p.status().equals("CONFIRMED"));
	}

	@Test
	void deleteUnpaidReceiptAllowsSameExcelRowToBeImportedAgainExactlyOnce() {
		var file = bank("확인할이름", "50000");
		var payment = service.importFile(user, property, file).payments().getFirst();
		assertThat(service.delete(user, property, payment.id()).payments()).isEmpty();
		service.delete(user, property, payment.id());
		assertThat(jdbc.queryForObject("select deleted_by from payments where id=?", UUID.class, payment.id()))
		    .isEqualTo(user);
		assertThat(jdbc.queryForObject("select count(*) from payment_events where action='DELETED'", Long.class))
		    .isEqualTo(1);
		assertThat(service.preview(user, property, file).duplicateCount()).isZero();
		assertThat(service.preview(user, property, file).rows()).hasSize(1);
		var reimported = service.importFile(user, property, file);
		service.importFile(user, property, file);
		assertThat(reimported.payments()).hasSize(1)
		    .allMatch(p -> p.status().equals("PENDING") && !p.id().equals(payment.id()));
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where deleted_at is null", Long.class))
		    .isEqualTo(1);
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
	}

	@Test
	void deletePendingHeldAndManualDraftsAndEnforceScope() {
		var pending = service.importFile(user, property, bank("미확인", "10000")).payments().getFirst();
		assertThatThrownBy(() -> service.delete(user, UUID.randomUUID(), pending.id()))
		    .isInstanceOf(AuthException.class);
		service.hold(user, property, pending.id(), "확인");
		service.delete(user, property, pending.id());
		UUID draft = manual("50000");
		service.delete(user, property, draft);
		assertThat(service.workspace(user, property).payments()).isEmpty();
		var newPending = service.importFile(user, property, bank("또다른미확인", "20000")).payments().getFirst();
		service.delete(user, property, newPending.id());
		assertThat(service.workspace(user, property).payments()).isEmpty();
	}

	@Test
	void failedDeleteRollsBackDraftAndBankDeduplicationKeyTogether() {
		var file = bank("미확인", "50000");
		var payment = service.importFile(user, property, file).payments().getFirst();
		jdbc.execute(
		    "create function fail_payment_event() returns trigger language plpgsql as $$ begin if NEW.action='DELETED' then raise exception 'test failure';end if;return NEW;end $$");
		jdbc.execute(
		    "create trigger payment_event_failure before insert on payment_events for each row execute function fail_payment_event()");
		assertThatThrownBy(() -> service.delete(user, property, payment.id())).isInstanceOf(RuntimeException.class);
		assertThat(service.workspace(user, property).payments()).hasSize(1).allMatch(p -> p.status().equals("PENDING"));
		assertThat(jdbc.queryForObject("select count(*) from bank_transactions where deleted_at is null", Long.class))
		    .isEqualTo(1);
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(1);
	}

	@Test
	void oldDepositCanBeManuallyConfirmedAgainstCurrentUnitWithoutReceiptMonthBill() {
		var file = csv("입금일,입금자명,입금액\n2026-08-20,103-302(8),50000");
		var payment = service.importFile(user, property, file).payments().getFirst();
		assertThat(payment.unitId()).isEmpty();
		assertThat(payment.status()).isEqualTo("PENDING");
		var confirmed = service.confirm(user, property, payment.id(), new PaymentRequests.Confirm(unit, null, null));
		assertThat(confirmed.payments().getFirst().status()).isEqualTo("CONFIRMED");
		assertThat(confirmed.payments().getFirst().payer()).isEqualTo("103-302(8)");
		assertThat(confirmed.payments().getFirst().allocations()).hasSize(1);
	}

	@Test
	void selectedDeletionIsAtomicAndDeletedRowsCanBeReimported() {
		var file = csv("입금일,입금자명,입금액\n2026-08-01,미확인하나,50000\n2026-08-02,미확인둘,50000");
		var imported = service.importFile(user, property, file);
		List<UUID> ids = imported.payments().stream().map(element -> element.id()).toList();
		UUID confirmed = manual("50000");
		service.confirm(user, property, confirmed, new PaymentRequests.Confirm(unit, null, null));
		assertThatThrownBy(() -> service.deleteMany(user, property,
		    new PaymentRequests.DeleteMany(List.of(ids.getFirst(), confirmed)))).isInstanceOf(BusinessException.class);
		assertThat(service.preview(user, property, file).duplicateCount()).isEqualTo(2);
		assertThat(service.workspace(user, property).payments()).hasSize(3);
		service.deleteMany(user, property, new PaymentRequests.DeleteMany(ids));
		assertThat(service.preview(user, property, file).rows()).hasSize(2);
		assertThat(service.importFile(user, property, file).payments()).hasSize(3);
	}

	@Test
	void migrationReleasesPreviouslyDeletedOrphanBankKeysAndKeepsActiveReceipts() {
		var file = csv("입금일,입금자명,입금액\n2026-08-01,삭제할입금,50000\n2026-08-02,유지할입금,50000");
		var imported = service.importFile(user, property, file);
		var deleted = imported.payments().stream().filter(p -> p.payer().equals("삭제할입금")).findFirst().orElseThrow();
		service.delete(user, property, deleted.id());
		String schema = "bank_reimport_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261016120311").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
		    "bank_transactions", "payments")) {
			String columns = jdbc.queryForObject(
			    "select string_agg(quote_ident(column_name),',' order by ordinal_position) from information_schema.columns where table_schema=? and table_name=?",
			    String.class, schema, table);
			jdbc.execute("insert into " + schema + "." + table + "(" + columns + ") select " + columns + " from public."
			    + table);
		}
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pendingMigrations = upgraded.info().pending().length;
		assertThat(pendingMigrations).isPositive();
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
		upgraded.validate();
		assertThat(jdbc.queryForObject(
		    "select count(*) from " + schema + ".bank_transactions where deleted_at is not null", Long.class))
		    .isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".bank_transactions where deleted_at is null",
		    Long.class)).isEqualTo(1);
		assertThat(
		    jdbc.queryForObject("select count(*) from " + schema + ".payments where deleted_at is null", Long.class))
		    .isEqualTo(1);
		String columns = "property_id,bank_account_id,transaction_date,amount,payer_name_encrypted,payer_name_hmac,memo_encrypted,bank_reference,deduplication_key,imported_by,imported_at";
		jdbc.execute("insert into " + schema + ".bank_transactions(id," + columns + ") select gen_random_uuid(),"
		    + columns + " from " + schema + ".bank_transactions where deleted_at is not null");
		assertThatThrownBy(() -> jdbc
		    .execute("insert into " + schema + ".bank_transactions(id," + columns + ") select gen_random_uuid(),"
		        + columns + " from " + schema + ".bank_transactions where deleted_at is not null"))
		    .isInstanceOf(DataAccessException.class);
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 이미 적용한 초기 파일은 보존하고 후속 Migration에서 미완료 주민 코드만 철회합니다. */
	@Test
	void residentInvitationUpgradePreservesApprovedHistoryAndAppliedChecksums() {
		String schema = "resident_invitation_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261017010845").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "residents"))
			copyPreviousTable(schema, table);
		var resident = jdbc.queryForObject(
		    "select id from residents where property_id=? and deleted_at is null limit 1", UUID.class, property);
		UUID pending = UUID.randomUUID(), approved = UUID.randomUUID();
		for (var id : List.of(pending, approved)) {
			boolean finished = id.equals(approved);
			jdbc.update("insert into " + schema
			    + ".member_invitations(id,property_id,resident_id,unit_id,token_hash,role,status,created_by,created_at,expires_at,requested_by,requested_at,reviewed_by,reviewed_at) "
			    + "values (?,?,?,?,?,'RESIDENT',?,?,now(),now()+interval '1 day',?,now(),?,?)", id, property, resident,
			    unit, (finished ? "a" : "b").repeat(64), finished ? "APPROVED" : "REQUESTED", user, user,
			    finished ? user : null, finished ? OffsetDateTime.now(clock) : null);
		}
		assertThat(jdbc.queryForObject(
		    "select checksum from " + schema + ".flyway_schema_history where version='20261017005820'", Integer.class))
		    .isEqualTo(2081659831);
		assertThat(jdbc.queryForObject(
		    "select checksum from " + schema + ".flyway_schema_history where version='20261017010845'", Integer.class))
		    .isEqualTo(1109723267);
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pendingMigrations = upgraded.info().pending().length;
		assertThat(pendingMigrations).isPositive();
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
		upgraded.validate();
		assertThat(jdbc.queryForObject("select status from " + schema + ".member_invitations where id=?", String.class,
		    pending)).isEqualTo("REVOKED");
		assertThat(jdbc.queryForObject("select status from " + schema + ".member_invitations where id=?", String.class,
		    approved)).isEqualTo("APPROVED");
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".member_invitations", Long.class))
		    .isEqualTo(2);
		assertThatThrownBy(
		    () -> jdbc.update(
		        "update " + schema
		            + ".member_invitations set status='REQUESTED',reviewed_by=null,reviewed_at=null where id=?",
		        pending))
		    .isInstanceOf(DataAccessException.class);
		jdbc.execute("drop schema " + schema + " cascade");
	}

	@Test
	void databaseGuardRejectsOverAllocationAndChangingPaidCharge() {
		UUID id = manual("50000");
		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).execute(status -> {
			jdbc.update("update payments set status='CONFIRMED',confirmed_by=?,confirmed_at=now() where id=?", user,
			    id);
			jdbc.update(
			    "insert into payment_allocations(id,property_id,payment_id,charge_id,allocated_amount,status,allocated_by,allocated_at) "
			        + "values (?,?,?,?,60000,'ACTIVE',?,now())",
			    UUID.randomUUID(), property, id, charge, user);
			return null;
		})).isInstanceOf(RuntimeException.class);
		assertThat(count("payment_allocations")).isZero();
		service.confirm(user, property, id, confirm("50000"));
		assertThatThrownBy(
		    () -> billing.cancelCurrentMonthUnits(user, property, List.of(unit), OffsetDateTime.now(clock)))
		    .isInstanceOf(BillingException.class);
		assertThatThrownBy(() -> jdbc.update("update charges set status='EXCLUDED_VACANT' where id=?", charge))
		    .isInstanceOf(DataAccessException.class);
	}

	@Test
	void lateFailureRollsBackPaymentAllocationAndEventTogether() {
		UUID id = manual("50000");
		jdbc.execute(
		    "create function fail_payment_event() returns trigger language plpgsql as $$ begin raise exception 'test failure';end $$");
		jdbc.execute(
		    "create trigger payment_event_failure before insert on payment_events for each row execute function fail_payment_event()");
		assertThatThrownBy(() -> service.confirm(user, property, id, confirm("50000")))
		    .isInstanceOf(RuntimeException.class);
		assertThat(count("payment_allocations")).isZero();
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, id))
		    .isEqualTo("PENDING");
	}

	@Test
	void unauthorizedScopeMissingRepresentativeAndNonpositiveChargeAreRejected() {
		UUID id = manual("50000");
		assertThatThrownBy(() -> service.confirm(user, UUID.randomUUID(), id, confirm("50000")))
		    .isInstanceOf(AuthException.class);
		jdbc.update("update charges set total_amount=-500 where id=?", charge);
		assertThat(service.workspace(user, property).charges().stream().filter(c -> c.id().equals(charge)).findFirst()
		    .orElseThrow().amount()).isEqualTo("-500");
		assertThatThrownBy(() -> service.confirm(user, property, id, confirm("1")))
		    .isInstanceOf(BusinessException.class);
		jdbc.update("update unit_residents set is_household_rep=false where unit_id=?", unit);
		assertThatThrownBy(() -> manual("50000")).isInstanceOf(BusinessException.class);
		jdbc.update("update property_members set role='RESIDENT' where property_id=? and user_id=?", property, user);
		assertThatThrownBy(() -> service.workspace(user, property)).isInstanceOf(AuthException.class);
	}

	@Test
	void upgradeKeepsExistingResidentsAccountsAndBillsWithoutCreatingSampleReceipts() {
		String schema = "payment_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261012063902").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
		    "unit_residents", "fee_templates", "fee_template_items", "billing_periods", "charges", "charge_items"))
			copyPreviousTable(schema, table);
		List<Map<String, Object>> before = jdbc.queryForList("select * from " + schema + ".charges order by id");
		before.forEach(row -> { row.put("charge_type", "MONTHLY"); row.put("billing_addition_id", null); });
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pendingMigrations = upgraded.info().pending().length;
		assertThat(pendingMigrations).isPositive();
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
		upgraded.validate();
		assertThat(jdbc.queryForList("select * from " + schema + ".charges order by id")).isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".residents", Long.class)).isEqualTo(3);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".payments", Long.class)).isZero();
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 실제 적용된 초기 체크섬에서 업그레이드해도 원본·확정 수납·배분을 그대로 유지해야 합니다. */
	@Test
	void appliedPaymentMigrationUpgradesWithoutChecksumRepairOrReceiptChanges() {
		UUID id = manual("80000");
		service.confirm(user, property, id, confirm("50000"));
		service.importFile(user, property, bank("이대표", "25000"));
		String schema = "applied_payment_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261015231910").load();
		previous.migrate();
		assertThat(previous.info().current().getChecksum()).isEqualTo(940038749);
		// 초기 함수는 호출 당시 경로를 사용하므로 기존 DB 상태를 재현하는 복사도 같은 스키마에서 수행합니다.
		new TransactionTemplate(transactionManager).execute(status -> {
			jdbc.execute("set local search_path to " + schema + ",public");
			for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "residents",
			    "unit_residents", "fee_templates", "fee_template_items", "billing_periods", "charges", "charge_items"))
				copyPreviousTable(schema, table);
			String columns = "id,property_id,bank_account_id,transaction_date,amount,payer_name_encrypted,payer_name_hmac,"
			    + "memo_encrypted,bank_reference,deduplication_key,imported_by,imported_at";
			jdbc.execute("insert into " + schema + ".bank_transactions(" + columns + ") select " + columns
			    + " from public.bank_transactions");
			for (String table : List.of("payments", "payment_allocations", "payment_events")) {
				String previousColumns = jdbc.queryForObject(
				    "select string_agg(quote_ident(column_name),',' order by ordinal_position) from information_schema.columns where table_schema=? and table_name=?",
				    String.class, schema, table);
				jdbc.execute("insert into " + schema + "." + table + "(" + previousColumns + ") select "
				    + previousColumns + " from public." + table);
			}
			return null;
		});
		List<Map<String, Object>> receipts = jdbc.queryForList("select * from " + schema + ".payments order by id");
		receipts.forEach(row -> {
			row.put("deleted_at", null);
			row.put("deleted_by", null);
			row.put("receipt_type", "HOUSEHOLD");
			row.put("income_category_encrypted", null);
			row.put("income_note_encrypted", null);
		});
		List<Map<String, Object>> applied = jdbc
		    .queryForList("select * from " + schema + ".payment_allocations order by id");
		List<Map<String, Object>> originals = jdbc
		    .queryForList("select id,amount,payer_name_encrypted,deduplication_key from " + schema
		        + ".bank_transactions order by id");
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pendingMigrations = upgraded.info().pending().length;
		assertThat(pendingMigrations).isPositive();
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
		upgraded.validate();
		receipts.forEach(row -> {
			row.put("auto_match_eligible", true);
			row.put("cash_building_id", null);
			row.put("manual_purpose", "MANUAL".equals(row.get("source_type")) ? "HOUSEHOLD" : null);
		});
		assertThat(jdbc.queryForList("select * from " + schema + ".payments order by id")).isEqualTo(receipts);
		assertThat(jdbc.queryForList("select * from " + schema + ".payment_allocations order by id"))
		    .isEqualTo(applied);
		assertThat(jdbc.queryForList("select id,amount,payer_name_encrypted,deduplication_key from " + schema
		    + ".bank_transactions order by id")).isEqualTo(originals);
		assertThat(jdbc.queryForObject(
		    "select count(*) from " + schema + ".bank_transactions where transaction_time is null and balance is null",
		    Long.class)).isEqualTo(1);
		assertThat(jdbc.queryForList(
		    "select p.proconfig::text from pg_proc p join pg_namespace n on n.oid=p.pronamespace "
		        + "where n.nspname=? and p.proname in ('validate_payment_allocation','protect_allocated_charge')",
		    String.class, schema)).hasSize(2).allMatch(config -> config.contains(schema));
		assertThatThrownBy(
		    () -> jdbc.update("update " + schema + ".charges set status='EXCLUDED_VACANT' where id=?", charge))
		    .isInstanceOf(DataAccessException.class);
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 지출의 비율·조정 금액을 함께 저장하고 재시도·DB 제약·입금과의 검증 경계를 확인합니다. */
	@Test
	void expenseRatioRemainderPersistsPercentagesAndRejectsChangedReplayAndDatabaseRedistribution() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var request = new BankingRequests.ManualExpense(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15),
		    "172210", "전기요금", null, "RATIO", List.of(
		        new BankingRequests.Allocation(null, "외부 101동", "86105", "50"),
		        new BankingRequests.Allocation(targets.getFirst(), null, "43053", "25"),
		        new BankingRequests.Allocation(targets.getLast(), null, "43052", "25")));
		var saved = banking.manualExpense(user, property, request).rows().getFirst().expense();
		assertThat(saved.mode()).isEqualTo("RATIO");
		assertThat(saved.allocations()).extracting(part -> part.amount()).containsExactly("86105", "43053", "43052");
		assertThat(saved.allocations()).extracting(part -> part.percentage()).containsExactly("50.00", "25.00", "25.00");
		banking.manualExpense(user, property, request);
		assertThat(count("expenses")).isEqualTo(1);
		var changed = new BankingRequests.ManualExpense(request.id(), account, request.date(), request.amount(),
		    request.category(), null, "RATIO", List.of(
		        new BankingRequests.Allocation(null, "외부 101동", "86106", "50"),
		        new BankingRequests.Allocation(targets.getFirst(), null, "43052", "25"),
		        new BankingRequests.Allocation(targets.getLast(), null, "43052", "25")));
		assertThatThrownBy(() -> banking.manualExpense(user, property, changed)).hasMessage("BANK_REQUEST_CONFLICT");
		UUID invalid = UUID.randomUUID();
		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			jdbc.update("insert into expenses(id,property_id,bank_account_id,source_type,expense_date,category_encrypted,total_amount,allocation_mode,save_as_rule,confirmed_by,confirmed_at) "
			    + "select ?,property_id,bank_account_id,source_type,expense_date,category_encrypted,total_amount,allocation_mode,false,confirmed_by,confirmed_at from expenses where id=?",
			    invalid, request.id());
			jdbc.update("insert into expense_allocations(id,property_id,expense_id,building_id,target_label_encrypted,allocated_amount,percentage,sort_order) "
			    + "select gen_random_uuid(),property_id,?,building_id,target_label_encrypted,case sort_order when 0 then 86104 when 1 then 43054 else 43052 end,percentage,sort_order from expense_allocations where expense_id=?",
			    invalid, request.id());
		})).hasStackTraceContaining("invalid expense ratio remainder");
		assertThat(count("expenses")).isEqualTo(1);
		// 입금도 같은 계산기로 선택한 한 곳의 잔액을 허용하고 입력한 비율을 보존합니다.
		var receipt = service.importFile(user, property, bank("입금 비율 검증", "101")).payments().getFirst();
		service.confirmOtherIncome(user, property, receipt.id(), new PaymentRequests.OtherIncome("이자", null));
		var confirmed = banking.confirmIncomeAllocation(user, property, receipt.bankTransactionId(),
		    new BankingRequests.Expense("이자", null, "RATIO", false, List.of(
		        new BankingRequests.Allocation(targets.getFirst(), null, "51", "50"),
		        new BankingRequests.Allocation(targets.getLast(), null, "50", "50"))));
		assertThat(confirmed.rows()).filteredOn(r -> receipt.id().equals(r.paymentId())).singleElement()
		    .satisfies(r -> assertThat(r.incomeAllocation().allocations()).extracting(a -> a.amount()).containsExactly("51", "50"));
	}

	/** 기적용 DB의 확정 지출과 체크섬은 보존하고 후속 Migration으로 비율 검증 함수만 확장합니다. */
	@Test
	void expenseRemainderMigrationPreservesExistingAllocations() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		banking.manualExpense(user, property,
		    manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets));
		String schema = "expense_remainder_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261108055709").load();
		previous.migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				jdbc.execute("set local search_path to " + schema + ",public");
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts",
				    "accounting_accounts", "expenses", "expense_allocations"))
					copyPreviousTable(schema, table);
			});
			var snapshots = jdbc.queryForList("select * from " + schema + ".expense_allocations order by id");
				var checksums = jdbc.queryForList("select version,checksum from " + schema + ".flyway_schema_history where version is not null order by installed_rank");
			var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261113074851").load();
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForList("select * from " + schema + ".expense_allocations order by id")).isEqualTo(snapshots);
			assertThat(jdbc.queryForList("select version,checksum from " + schema
			    + ".flyway_schema_history where version<>'20261113074851' order by installed_rank")).isEqualTo(checksums);
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 은행 원본 없는 등록은 요청 UUID로 멱등 처리하고 지출·배분·작성자를 확정 이력으로 보존합니다. */
	@Test
	void manualExpenseStoresWithoutBankSourceAndRejectsChangedReplay() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		var request = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		var row = banking.manualExpense(user, property, request).rows().getFirst();
		assertThat(row.id()).isEqualTo(request.id());
		assertThat(row.sourceType()).isEqualTo("MANUAL");
		assertThat(row.date()).isEqualTo(request.date());
		assertThat(row.expense().category()).isEqualTo("공용 청소비");
		assertThat(row.expense().note()).isEqualTo("직접 등록");
		assertThat(row.expense().allocations()).extracting(a -> a.amount()).containsOnly("5000");
		assertThat(row.balance()).isNull();
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(banking.manualExpense(user, property, request).rows()).hasSize(1);
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_allocations")).isEqualTo(2);
		assertThatThrownBy(() -> banking.manualExpense(user, property,
		    new BankingRequests.ManualExpense(request.id(), account, request.date(), "12000", request.category(),
		        request.note(), request.mode(), request.allocations())))
		    .isInstanceOf(BusinessException.class).hasMessage("BANK_REQUEST_CONFLICT");
		jdbc.update("update buildings set name='이름 변경',status='INACTIVE' where id=?", targets.getFirst());
		assertThat(banking.manualExpense(user, property, request).rows().getFirst().expense().allocations())
		    .extracting(a -> a.label()).contains("102동");
		assertThatThrownBy(() -> jdbc.update("update expenses set total_amount=1 where id=?", request.id()))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("delete from expense_allocations where expense_id=?", request.id()))
		    .isInstanceOf(DataAccessException.class);
	}

	/** 회계 시작 전 최초 과목 저장·코드 검증·재시도와 조회가 같은 계정 ID를 사용합니다. */
	@Test
	void expenseAccountSelectionWorksBeforeAccountingSetupAndRejectsChangedReplay() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		var original = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		var selected = new BankingRequests.ManualExpense(original.id(), original.accountId(), original.date(),
		    original.amount(), original.category(), original.note(), original.mode(), original.allocations(), "812");
		var row = banking.manualExpense(user, property, selected).rows().getFirst();
		assertThat(row.expense().accountCode()).isEqualTo("812");
		assertThat(row.expense().accountName()).isEqualTo("보험료");
		assertThat(jdbc.queryForObject("select count(*) from accounting_profiles where property_id=?", Integer.class, property)).isZero();
		assertThat(jdbc.queryForObject("select a.code from expenses e join accounting_accounts a on a.id=e.accounting_account_id where e.id=?", String.class, selected.id())).isEqualTo("812");
		assertThat(banking.manualExpense(user, property, selected).rows()).hasSize(1);
		assertThatThrownBy(() -> banking.manualExpense(user, property, original)).isInstanceOf(BusinessException.class);
		var invalid = new BankingRequests.ManualExpense(UUID.randomUUID(), account, original.date(), "10000",
		    original.category(), original.note(), original.mode(), original.allocations(), "899");
		assertThatThrownBy(() -> banking.manualExpense(user, property, invalid))
		    .isInstanceOf(BusinessException.class);
		assertThat(banking.workspace(user, property).rows()).hasSize(1);
		assertThat(banking.workspace(user, property).expenseAccounts()).extracting(value -> value.code())
		    .contains("801", "812", "813").doesNotContain("401");
	}

	/** 과거 수동 출금은 기준일 이전도 등록하고 해당 월에 표시하며 기준 잔고 앞의 잔액은 역산합니다. */
	@Test
	void manualExpenseBalancesUseActualDateAndKeepBankConfirmationSeparate() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "200000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    targets.stream().map(id -> new BankingBalanceRequests.OpeningPart(id, "100000")).toList(), account));
		// 통장 등록일보다 이른 수동 거래도 실제 과거 사용 근거로 조회할 수 있어야 합니다.
		jdbc.update("update bank_accounts set valid_from=date '2026-10-01' where id=?", account);
		jdbc.update("update properties set balance_cutoff_date=date '2026-09-30' where id=?", property);
		banking.manualExpense(user, property,
		    manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 9, 15), "2000", targets));
		banking.manualExpense(user, property,
		    manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 9, 30), "1000", targets));
		var october = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, october);
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.entries()).hasSize(2).allMatch(e -> e.id().equals(october.id()));
		assertThat(view.buildings()).extracting(b -> b.expense()).containsOnly("5000");
		assertThat(view.buildings()).extracting(b -> b.balance()).containsOnly("95000");
		assertThat(view.accounts().getFirst().calculatedBalance()).isEqualTo("190000");
		assertThat(view.bankBalance()).isEqualTo("200000");
		assertThat(view.accounts().getFirst().balance()).isEqualTo("200000");
		var september = cashBalances.workspace(user, property, "2026-09", account);
		assertThat(september.accountId()).isEqualTo(account);
		assertThat(september.entries()).hasSize(4);
		assertThat(september.buildings()).extracting(b -> b.expense()).containsOnly("1500");
		assertThat(september.buildings()).extracting(b -> b.startBalance()).containsOnly("101500");
		assertThat(september.buildings()).extracting(b -> b.balance()).containsOnly("100000");
	}

	@Test
	void manualExpenseRejectsUnauthorizedFutureClosedForeignAccountAndInvalidAllocationAtomically() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		var stranger = users.saveAndFlush(User.create("다른 관리자", null)).getId();
		var request = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		assertThatThrownBy(() -> banking.manualExpense(stranger, property, request)).isInstanceOf(AuthException.class);
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비");
		bankAccountSettings.close(user, property, second.accountId(),
		    new BankAccountSettings.Close(second.updatedAt()));
		for (var invalid : List.of(
		    manualExpenseRequest(UUID.randomUUID(), UUID.randomUUID(), request.date(), "10000", targets),
		    manualExpenseRequest(UUID.randomUUID(), second.accountId(), request.date(), "10000", targets),
		    manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 16), "10000", targets),
		    manualExpenseRequest(UUID.randomUUID(), account, request.date(), "0", targets),
		    manualExpenseRequest(UUID.randomUUID(), account, request.date(), "10001", targets),
		    manualExpenseRequest(UUID.randomUUID(), account, request.date(), "10000", List.of(UUID.randomUUID()))))
			assertThatThrownBy(() -> banking.manualExpense(user, property, invalid))
			    .isInstanceOf(BusinessException.class);
		assertThat(count("expenses")).isZero();
		assertThat(count("expense_allocations")).isZero();
		assertThat(count("bank_transactions")).isZero();
		// 배분 저장 중 DB 오류가 발생해도 지출 머리글만 남기지 않습니다.
		jdbc.execute(
		    "create function fail_manual_expense_part() returns trigger language plpgsql as $$ begin raise exception 'test'; end $$");
		jdbc.execute(
		    "create trigger fail_manual_part before insert on expense_allocations for each row execute function fail_manual_expense_part()");
		try {
			assertThatThrownBy(() -> banking.manualExpense(user, property, request))
			    .isInstanceOf(DataAccessException.class);
			assertThat(count("expenses")).isZero();
		} finally {
			jdbc.execute("drop function fail_manual_expense_part() cascade");
		}
	}

	/** 동 부담은 동별로, 외부 부담은 정산으로 귀속하고 통장에서는 출금 전액만 한 번 차감합니다. */
	@Test
	void manualExpenseExternalRecoveryUsesSameAccountAndPreservesSourceAbsence() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "200000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    targets.stream().map(id -> new BankingBalanceRequests.OpeningPart(id, "100000")).toList(), account));
		var request = new BankingRequests.ManualExpense(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "3000",
		    "전기료", null, "AMOUNT",
		    List.of(new BankingRequests.Allocation(targets.getFirst(), null, "1000", null),
		        new BankingRequests.Allocation(targets.getLast(), null, "1000", null),
		        new BankingRequests.Allocation(null, "외부 관리단", "1000", null)));
		banking.manualExpense(user, property, request);
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.accounts().getFirst().calculatedBalance()).isEqualTo("197000");
		assertThat(view.buildings()).extracting(b -> b.balance()).containsOnly("99000");
		var external = view.externals().getFirst();
		assertThat(external.transactionId()).isNull();
		assertThat(external.remaining()).isEqualTo("1000");
		UUID payment = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(payment, null, request.date(), "1000", account,
		    "OTHER", "외부 관리단", "분담금", null, null));
		cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), external.id(), payment, "1000"));
		assertThat(cashBalances.workspace(user, property, "2026-10", account).externals().getFirst().remaining())
		    .isEqualTo("0");
		assertThat(count("bank_transactions")).isZero();
	}

	/** 이전 스키마의 활성·삭제 원본과 확정 배분을 복사해 새 컬럼 보정·불변성 유지를 검증합니다. */
	@Test
	void manualExpenseMigrationPreservesImportedExpenseAndAllocationHistory() {
		List<UUID> targets = manualIncomeBuildings();
		var file = csv("거래일,적요,출금액,입금액\n2026-10-15,청소비,6000,0");
		var preview = banking.preview(user, property, file);
		banking.upload(user, property, file,
		    new BankingRequests.Import(List.of(new BankingRequests.Selection(preview.rows().getFirst().id(), null, null,
		        null, new BankingRequests.Expense("청소비", null, "EQUAL", false,
		            targets.stream().map(id -> new BankingRequests.Allocation(id, null, null, null)).toList())))));
		String schema = "manual_expense_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261018062533").load();
		previous.migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts",
				    "bank_transactions", "expenses", "expense_allocations"))
					copyPreviousTable(schema, table);
			});
			jdbc.update("update " + schema + ".bank_transactions set deleted_at=now(),deleted_by=?", user);
			var beforeExpenses = jdbc
			    .queryForList("select id,property_id,bank_transaction_id,category_encrypted,total_amount from " + schema
			        + ".expenses order by id");
			var beforeParts = jdbc.queryForList("select * from " + schema + ".expense_allocations order by id");
			var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).load();
			upgraded.migrate();
			upgraded.validate();
			assertThat(
			    jdbc.queryForList("select id,property_id,bank_transaction_id,category_encrypted,total_amount from "
			        + schema + ".expenses order by id"))
			    .isEqualTo(beforeExpenses);
			assertThat(jdbc.queryForList("select * from " + schema + ".expense_allocations order by id"))
			    .isEqualTo(beforeParts);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".expenses e join " + schema
			    + ".bank_transactions b on b.id=e.bank_transaction_id where e.bank_account_id=b.bank_account_id"
			    + " and e.expense_date=b.transaction_date and e.source_type='BANK_IMPORT'", Long.class)).isEqualTo(1);
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 수동 원본도 103으로 연결하고 재분류·삭제해도 현금 원장과 불변 감사 이력이 일치해야 합니다. */
	@Test
	void manualTransferClassificationPreservesCashAndRequiresCancellationBeforeDeletion() {
		List<UUID> targets = manualIncomeBuildings();
		UUID incomingAccount = bankAccountSettings.read(user, property).accountId();
		UUID outgoingAccount = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		seedAccountOpening(incomingAccount, "100000");
		seedAccountOpening(outgoingAccount, "100000");
		UUID expense = UUID.randomUUID(), receipt = UUID.randomUUID(), interest = UUID.randomUUID();
		LocalDate date = LocalDate.of(2026, 10, 15);
		banking.manualExpense(user, property, manualExpenseRequest(expense, outgoingAccount, date, "10000", targets));
		service.manual(user, property, new PaymentRequests.Manual(receipt, null, date, "10000", incomingAccount,
			"SHARED", "카카오뱅크", "예금이자", null, manualIncomeSplit(targets, "EQUAL", "0", "0")));
		service.manual(user, property, new PaymentRequests.Manual(interest, null, date, "106", incomingAccount,
			"SHARED", "은행", "예금이자", null, manualIncomeSplit(targets, "EQUAL", "0", "0")));
		var cash = cashBalances.workspace(user, property, "2026-10");
		var initial = incomeStatements.get(user, property, "2026-10", "2026-10", null);
		UUID transfer = initial.accounts().stream().filter(a -> a.code().equals("103")).findFirst().orElseThrow().id();
		UUID cost = initial.accounts().stream().filter(a -> a.code().equals("802")).findFirst().orElseThrow().id();
		assertThat(initial.expenses()).singleElement().satisfies(row ->
			assertThat(row.transferCandidates()).extracting(c -> c.paymentId()).containsExactly(receipt));
		assertThatThrownBy(() -> accountingWrites.reviewExpense(user, property, expense,
			new AccountingRequests.ReviewExpense(transfer, null, 0, null, interest)))
			.isInstanceOf(AccountingException.class);
		assertThat(count("expense_accounting_reviews")).isZero();
		accountingWrites.reviewExpense(user, property, expense,
			new AccountingRequests.ReviewExpense(transfer, null, 0, null, receipt));
		var classified = incomeStatements.get(user, property, "2026-10", "2026-10", null);
		assertThat(classified.expenses()).singleElement().satisfies(row -> {
			assertThat(row.accountId()).isEqualTo(transfer);
			assertThat(row.transferPaymentId()).isEqualTo(receipt);
		});
		assertThat(classified.records()).noneMatch(row -> row.id().contains(expense.toString()) || row.id().contains(receipt.toString()));
		assertThat(classified.otherIncomes()).anyMatch(row -> row.id().equals(interest));
		assertThat(cashBalances.workspace(user, property, "2026-10").accounts()).isEqualTo(cash.accounts());
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).isEqualTo(cash.buildings());
		accountingWrites.reviewExpense(user, property, expense, new AccountingRequests.ReviewExpense(cost, null, 1, null));
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).records())
			.anyMatch(row -> row.id().contains(expense.toString())).anyMatch(row -> row.id().contains(receipt.toString()));
		accountingWrites.reviewExpense(user, property, expense,
			new AccountingRequests.ReviewExpense(transfer, null, 2, null, receipt));
		assertThatThrownBy(() -> banking.deleteMany(user, property,
			new BankingRequests.DeleteMany(List.of(), List.of(), List.of(expense))))
			.isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_CANCEL_REQUIRED"));
		accountingWrites.reviewExpense(user, property, expense, new AccountingRequests.ReviewExpense(cost, null, 3, null));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(), List.of(receipt), List.of(expense)));
		assertThat(banking.workspace(user, property).rows()).noneMatch(row -> row.expense() != null);
		assertThat(service.workspace(user, property).payments()).noneMatch(row -> row.id().equals(receipt));
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_allocations")).isEqualTo(2);
		assertThat(count("accounting_transfer_matches")).isEqualTo(2);
		assertThat(count("expense_accounting_reviews")).isEqualTo(4);
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, receipt)).isEqualTo("CANCELED");
		assertLedger(outgoingAccount, "100000");
		assertLedger(incomingAccount, "100106");
		assertThatThrownBy(() -> banking.manualExpense(user, property,
			manualExpenseRequest(expense, outgoingAccount, date, "10000", targets))).isInstanceOf(BusinessException.class);
	}

	/** 확정 이체는 선행 취소를 요구하고 취소 후에도 한쪽만 삭제하지 못하게 보호합니다. */
	@Test
	void deletingTransferRequiresExplicitCancellationAndBothDisplayedRows() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "100000");
		UUID original = transferFile(first, "EXPENSE", "10000", "90000");
		UUID transfer = UUID.randomUUID();
		banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(transfer, original, second));
		assertThatThrownBy(() -> banking.deleteMany(user, property,
			new BankingRequests.DeleteMany(List.of(original, UUID.randomUUID())))).isInstanceOf(BusinessException.class);
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(original, transfer))))
			.isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_CANCEL_REQUIRED"));
		banking.cancelTransfer(user, property, transfer);
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(original))))
			.isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_DELETE_PAIR_REQUIRED"));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(original, transfer)));
		assertThat(banking.workspace(user, property).rows()).isEmpty();
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(jdbc.queryForObject("select canceled_at is not null from bank_transfer_postings where id=?", Boolean.class, transfer)).isTrue();
	}

	/** 기존 지출·배분을 유지하고 연결·재시도·원본 삭제 전후 통장 잔고를 한 번만 계산합니다. */
	@Test
	void manualExpenseBankLinkPreservesAmountsAndDeletionRestoresManual() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "200000");
		var request = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		var expense = banking.manualExpense(user, property, request).rows().getFirst().expense();
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,청소비,10000,0"), account);
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance()).isEqualTo("180000");
		var linked = banking.linkManualExpense(user, property, source, request.id());
		assertThat(linked.rows()).singleElement().satisfies(row -> {
			assertThat(row.id()).isEqualTo(source);
			assertThat(row.expense().id()).isEqualTo(request.id());
			assertThat(row.expense().allocations()).isEqualTo(expense.allocations());
			assertThat(row.expense().manualBankLinked()).isTrue();
		});
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance()).isEqualTo("190000");
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_allocations")).isEqualTo(2);
		assertThat(count("expense_bank_links")).isEqualTo(1);
		assertThat(banking.linkManualExpense(user, property, source, request.id()).rows()).hasSize(1);
		assertThatThrownBy(() -> banking.linkManualExpense(user, property, source, UUID.randomUUID()))
		    .hasMessage("EXPENSE_BANK_LINK_CONFLICT");
		assertThatThrownBy(() -> banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(), List.of(), List.of(request.id()))))
		    .hasMessage("EXPENSE_DELETE_NOT_ALLOWED");
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(source)));
		var restored = banking.linkManualExpense(user, property, source, request.id());
		assertThat(restored.rows()).singleElement().satisfies(row -> {
			assertThat(row.id()).isEqualTo(request.id());
			assertThat(row.sourceType()).isEqualTo("MANUAL");
			assertThat(row.expense().manualBankLinked()).isFalse();
		});
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance()).isEqualTo("190000");
		assertThat(count("expense_bank_links")).isEqualTo(1);
	}

	/** 외부 회수는 지출 배분 ID에 연결되어 은행 연결·원본 삭제 후에도 유지됩니다. */
	@Test
	void manualExpenseBankLinkKeepsExternalRecovery() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "200000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    targets.stream().map(id -> new BankingBalanceRequests.OpeningPart(id, "100000")).toList(), account));
		var request = new BankingRequests.ManualExpense(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "3000",
		    "공동 비용", null, "AMOUNT", List.of(
		        new BankingRequests.Allocation(targets.getFirst(), null, "2000", null),
		        new BankingRequests.Allocation(null, "외부 관리단", "1000", null)));
		banking.manualExpense(user, property, request);
		var external = cashBalances.workspace(user, property, "2026-10", account).externals().getFirst();
		UUID payment = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(payment, null, request.date(), "1000", account,
		    "OTHER", "외부 관리단", "분담금", null, null));
		cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), external.id(), payment, "1000"));
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,공동비,3000,0"), account);
		banking.linkManualExpense(user, property, source, request.id());
		assertThat(cashBalances.workspace(user, property, "2026-10", account).externals()).singleElement()
		    .satisfies(item -> {
			    assertThat(item.id()).isEqualTo(external.id());
			    assertThat(item.remaining()).isEqualTo("0");
		    });
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(source)));
		assertThat(cashBalances.workspace(user, property, "2026-10", account).externals().getFirst().remaining()).isEqualTo("0");
		assertThat(count("external_settlement_links")).isEqualTo(1);
	}

	/** 선택 전체를 원자적으로 처리하며 별도 지출 확정은 중복 후보의 명시적 확인을 요구합니다. */
	@Test
	void manualExpenseBankLinkUploadIsAtomicAndRequiresDuplicateReview() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, manual);
		var file = csv("거래일,적요,출금액,입금액\n2026-10-15,청소1,10000,0\n2026-10-15,청소2,10000,0");
		var preview = banking.preview(user, property, file, account);
		var bad = new BankingRequests.Import(preview.rows().stream()
		    .map(row -> expenseLinkChoice(row.id(), manual.id())).toList(), account);
		assertThatThrownBy(() -> banking.upload(user, property, file, bad)).hasMessage("EXPENSE_BANK_LINK_CONFLICT");
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("expense_bank_links")).isZero();
		assertThat(jdbc.queryForObject("select bank_transaction_id from expenses where id=?", UUID.class, manual.id())).isNull();
		var duplicate = new BankingRequests.Expense("별도 비용", null, "EQUAL", false, manual.allocations());
		var newExpense = new BankingRequests.Import(List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		    null, null, null, duplicate)), account);
		assertThatThrownBy(() -> banking.upload(user, property, file, newExpense)).hasMessage("EXPENSE_DUPLICATE_REVIEW_REQUIRED");
		assertThat(count("bank_transactions")).isZero();
		var selected = new BankingRequests.Import(List.of(expenseLinkChoice(preview.rows().getFirst().id(), manual.id())), account);
		banking.upload(user, property, file, selected);
		banking.upload(user, property, file, selected);
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("expenses")).isEqualTo(1);
		assertThat(count("expense_bank_links")).isEqualTo(1);
	}

	/** 커밋 전 롤백 뒤 재시도와 동시 중복 실행은 원본 ID·지출 ID의 같은 연결을 한 번만 반영합니다. */
	@Test
	void manualExpenseBankLinkRollsBackAndConcurrentRetriesApplyOnce() throws Exception {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, manual);
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,청소비,10000,0"), account);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			banking.linkManualExpense(user, property, source, manual.id());
			status.setRollbackOnly();
		});
		assertThat(count("expense_bank_links")).isZero();
		CountDownLatch start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<?>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				results.add(pool.submit(() -> {
					start.await();
					return banking.linkManualExpense(user, property, source, manual.id());
				}));
			start.countDown();
			for (Future<?> result : results)
				result.get(15, TimeUnit.SECONDS);
		}
		assertThat(count("expense_bank_links")).isEqualTo(1);
		assertThat(banking.linkManualExpense(user, property, source, manual.id()).rows()).hasSize(1);
	}

	/** 권한·금액·날짜를 검증하고 직접 SQL로 연결 감사·은행 원본의 무결성을 우회할 수 없습니다. */
	@Test
	void manualExpenseBankLinkRejectsInvalidSourcesAndDatabaseBypass() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, manual);
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,청소비,10000,0"), account);
		UUID stranger = users.saveAndFlush(User.create("다른 계정", null)).getId();
		assertThatThrownBy(() -> banking.linkManualExpense(stranger, property, source, manual.id())).isInstanceOf(AuthException.class);
		UUID wrongAmount = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,다른 금액,12000,0"), account);
		UUID wrongDate = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-14,다른 날짜,10000,0"), account);
		for (UUID invalid : List.of(wrongAmount, wrongDate))
			assertThatThrownBy(() -> banking.linkManualExpense(user, property, invalid, manual.id()))
			    .hasMessage("EXPENSE_BANK_LINK_CONFLICT");
		assertThatThrownBy(() -> jdbc.update("update expenses set bank_transaction_id=? where id=?", source, manual.id()))
		    .isInstanceOf(DataAccessException.class);
		banking.linkManualExpense(user, property, source, manual.id());
		assertThatThrownBy(() -> banking.cancelExpense(user, property, manual.id()))
		    .hasMessage("EXPENSE_CANCEL_NOT_ALLOWED");
		assertThatThrownBy(() -> jdbc.update("update expenses set bank_transaction_id=null where id=?", manual.id()))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("update bank_transactions set transfer_candidate=true where id=?", source))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("delete from expense_bank_links where bank_transaction_id=?", source))
		    .isInstanceOf(DataAccessException.class);
	}

	/** 기존 확정의 중복 수정과 늦은 재시도가 같은 출금의 새 배분을 중복 반영하지 않아야 합니다. */
	@Test
	void bankExpenseCorrectionIsAtomicAndPreservesHistory() throws Exception {
		var targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "500000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    List.of(new BankingBalanceRequests.OpeningPart(targets.getFirst(), "250000"),
		        new BankingBalanceRequests.OpeningPart(targets.getLast(), "250000")), account));
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,관리실,300000,0"), account);
		var shares = targets.stream().map(id -> new BankingRequests.Allocation(id, null, null, null)).toList();
		var input = new BankingRequests.Expense("관리실", "기존", "EQUAL", true, shares, "801");
		var old = banking.confirmExpense(user, property, source, input).rows().getFirst().expense();
		var parts = List.of(new BankingRequests.Allocation(targets.getFirst(), null, "210000", "70"),
		    new BankingRequests.Allocation(null, "외부", "90000", "30"));
		var changed = new BankingRequests.Expense("청소비", "정정", "RATIO", false, parts, "802");
		var edit = new BankingRequests.EditExpense("801", changed);
		assertThatThrownBy(() -> banking.editExpense(user, property, old.id(),
		    new BankingRequests.EditExpense("802", changed))).hasMessage("EXPENSE_REVISION_CONFLICT");
		assertThatThrownBy(() -> banking.editExpense(user, property, old.id(),
		    new BankingRequests.EditExpense("801", new BankingRequests.Expense("청소비", null, "AMOUNT",
		        false, parts.subList(0, 1), "802")))).hasMessage("EXPENSE_ALLOCATION_MISMATCH");
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			banking.editExpense(user, property, old.id(), edit);
			status.setRollbackOnly();
		});
		assertThat(banking.workspace(user, property).rows().getFirst().expense()).isEqualTo(old);

		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			List<Future<UUID>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				results.add(pool.submit(() -> {
					start.await();
					return banking.editExpense(user, property, old.id(), edit).rows().getFirst().expense().id();
				}));
			start.countDown();
			assertThat(results.getFirst().get(15, TimeUnit.SECONDS)).isEqualTo(results.getLast().get(15, TimeUnit.SECONDS));
		}

		var saved = banking.editExpense(user, property, old.id(), edit).rows().getFirst();
		assertThat(saved.id()).isEqualTo(source);
		assertThat(saved.amount()).isEqualTo("300000");
		assertThat(saved.date()).isEqualTo(LocalDate.of(2026, 10, 15));
		assertThat(saved.expense().category()).isEqualTo("청소비");
		assertThat(saved.expense().accountCode()).isEqualTo("802");
		assertThat(saved.expense().note()).isEqualTo("정정");
		assertThat(jdbc.queryForObject("select replaces_expense_id from expenses where id=?", UUID.class,
		    saved.expense().id())).isEqualTo(old.id());
		assertThat(jdbc.queryForObject("select count(*) from expense_allocations where expense_id=?",
		    Integer.class, old.id())).isEqualTo(2);
		assertThat(count("expenses")).isEqualTo(2);
		var cash = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(cash.accounts().getFirst().calculatedBalance()).isEqualTo("200000");
		assertThat(cash.buildings()).extracting(row -> row.expense()).containsExactlyInAnyOrder("210000", "0");
		assertThat(cash.externals()).hasSize(1);
		assertThatThrownBy(() -> banking.editExpense(user, property, old.id(),
		    new BankingRequests.EditExpense("801", input))).hasMessage("BANK_REQUEST_CONFLICT");
		var external = cash.externals().getFirst().id();
		cashBalances.decideSettlement(user, property,
		    new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(), external, true, 0L));
		assertThatThrownBy(() -> banking.editExpense(user, property, saved.expense().id(),
		    new BankingRequests.EditExpense("802", input))).hasMessage("EXPENSE_SETTLEMENT_EXCLUDED");
		cashBalances.decideSettlement(user, property,
		    new BankingBalanceRequests.SettlementDecision(UUID.randomUUID(), external, false, 1L));
		var restored = banking.editExpense(user, property, saved.expense().id(),
		    new BankingRequests.EditExpense("802", input));
		assertThat(restored.expenseRevisions()).containsEntry(source, 2L);
		assertThat(cashBalances.workspace(user, property, "2026-10", account).externals()).isEmpty();
		assertThatThrownBy(() -> banking.editExpense(user, property, old.id(), edit)).hasMessage("EXPENSE_REVISION_CONFLICT");
	}

	/** 취소를 동시에 요청하거나 새 분류 뒤 다시 요청해도 최초 확정과 동별 배분은 감사로만 남습니다. */
	@Test
	void bankExpenseCancellationKeepsCashAndAllowsOnlyFreshReclassification() throws Exception {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "500000");
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,관리실,300000,0"), account);
		var shares = targets.stream().map(id -> new BankingRequests.Allocation(id, null, null, null)).toList();
		var input = new BankingRequests.Expense("관리실", null, "EQUAL", true, shares, "801");
		UUID expense = banking.confirmExpense(user, property, source, input).rows().getFirst().expense().id();
		assertThat(payableCost()).isEqualByComparingTo("300000");
		var cash = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(cash.buildings()).hasSize(2).allMatch(row -> "150000".equals(row.expense()));
		assertThatThrownBy(() -> banking.cancelExpense(users.saveAndFlush(User.create("다른관리자", null)).getId(),
		    property, expense)).isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> banking.cancelExpense(user, property, source)).hasMessage("EXPENSE_NOT_FOUND");
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			banking.cancelExpense(user, property, expense);
			status.setRollbackOnly();
		});
		assertThat(banking.workspace(user, property).rows().getFirst().expense().id()).isEqualTo(expense);

		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			List<Future<String>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				results.add(pool.submit(() -> {
					start.await();
					return banking.cancelExpense(user, property, expense).rows().getFirst().status();
				}));
			start.countDown();
			for (Future<String> result : results)
				assertThat(result.get(15, TimeUnit.SECONDS)).isEqualTo("PENDING");
		}
		var canceled = banking.cancelExpense(user, property, expense);
		assertThat(canceled.rows()).singleElement().satisfies(row -> {
			assertThat(row.id()).isEqualTo(source);
			assertThat(row.expense()).isNull();
		});
		assertThat(canceled.rules()).isEmpty();
		assertThat(canceled.expenseRevisions()).containsEntry(source, 1L);
		assertThat(payableCost()).isZero();
		var after = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(after.buildings()).hasSize(2).allMatch(row -> "0".equals(row.expense()));
		assertThat(after.accounts().getFirst().calculatedBalance()).isEqualTo("200000");
		assertThat(jdbc.queryForObject("select deleted_by from expenses where id=? and canceled_bank_transaction_id=?",
		    UUID.class, expense, source)).isEqualTo(user);
		assertThat(jdbc.queryForObject("select count(*) from expense_allocations where expense_id=?",
		    Integer.class, expense)).isEqualTo(2);
		assertThatThrownBy(() -> jdbc.update("update expenses set deleted_at=now() where id=?", expense))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> banking.confirmExpense(user, property, source, input))
		    .hasMessage("EXPENSE_REVISION_CONFLICT");
		var changed = new BankingRequests.Expense("청소비", null, "EQUAL", false, shares, "802", false, 1);
		var saved = banking.confirmExpense(user, property, source, changed).rows().getFirst().expense();
		assertThat(saved.id()).isNotEqualTo(expense);
		assertThat(banking.cancelExpense(user, property, expense).rows().getFirst().expense()).isEqualTo(saved);
		assertThat(payableCost()).isEqualByComparingTo("300000");
	}

	/** 부담당자는 확정 후 계정과목을 변경할 수 없지만 과목을 유지한 일반 정정은 허용합니다. */
	@Test
	void bankExpenseCorrectionProtectsReviewedAccount() {
		UUID source = refundOutgoing("30000", "청소");
		var input = new BankingRequests.Expense("청소비", null, "PROPERTY", false, List.of(), "802");
		var saved = banking.confirmExpense(user, property, source, input).rows().getFirst().expense();
		jdbc.update("update property_members set role='MANAGER' where property_id=? and user_id=?", property, user);
		var different = new BankingRequests.Expense("관리실", null, "PROPERTY", false, List.of(), "801");
		assertThatThrownBy(() -> banking.editExpense(user, property, saved.id(),
		    new BankingRequests.EditExpense("802", different))).isInstanceOf(AuthException.class);
		var memo = new BankingRequests.Expense("청소비", "정정", "PROPERTY", false, List.of(), "802");
		var corrected = banking.editExpense(user, property, saved.id(),
		    new BankingRequests.EditExpense("802", memo)).rows().getFirst().expense();
		assertThat(corrected.accountCode()).isEqualTo("802");
		assertThat(corrected.note()).isEqualTo("정정");
	}

	/** 같은 은행 원본을 환급으로 다시 분류한 뒤 이전 지출 취소를 재시도해도 환급은 유지합니다. */
	@Test
	void bankExpenseCancellationAllowsRefundWithoutRestoringExpense() {
		UUID receipt = refundSource(), source = refundOutgoing("50000", "김대표");
		var input = new BankingRequests.Expense("비용", null, "PROPERTY", false, List.of());
		UUID expense = banking.confirmExpense(user, property, source, input).rows().stream()
		    .filter(row -> row.id().equals(source)).findFirst().orElseThrow().expense().id();
		banking.cancelExpense(user, property, expense);
		var refund = paymentRefunds.confirm(user, property,
		    new PaymentRefundRequests.Create(UUID.randomUUID(), source, receipt));
		var saved = banking.cancelExpense(user, property, expense).rows().stream()
		    .filter(row -> row.id().equals(source)).findFirst().orElseThrow();
		assertThat(saved.expense().id()).isEqualTo(refund.id());
		assertThat(saved.expense().refundPaymentId()).isEqualTo(receipt);
		assertThatThrownBy(() -> banking.cancelExpense(user, property, refund.id())).hasMessage("EXPENSE_NOT_FOUND");
	}

	/** 외부 회수 이력은 남기되 취소한 지출의 몫은 새 배분이 다시 사용할 수 있어야 합니다. */
	@Test
	void bankExpenseCancellationReleasesRecoveryAndRejectsOldUpload() {
		List<UUID> targets = manualIncomeBuildings();
		var file = csv("거래일,적요,출금액,입금액\n2026-10-15,공동비,3000,0");
		UUID preview = banking.preview(user, property, file).rows().getFirst().id();
		var shares = List.of(new BankingRequests.Allocation(targets.getFirst(), null, "2000", null),
		    new BankingRequests.Allocation(null, "외부", "1000", null));
		var input = new BankingRequests.Expense("공동비", null, "AMOUNT", false, shares);
		var selection = new BankingRequests.Import(List.of(new BankingRequests.Selection(preview, null, null, null, input)));
		var bank = banking.upload(user, property, file, selection).rows().getFirst();
		UUID payment = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(payment, null, bank.date(), "1000", bank.accountId(),
		    "OTHER", "외부", "분담금", null, null));
		UUID original = cashBalances.workspace(user, property, "2026-10").externals().getFirst().id();
		cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), original, payment, "1000"));
		assertThatThrownBy(() -> banking.editExpense(user, property, bank.expense().id(),
		    new BankingRequests.EditExpense(bank.expense().accountCode(), input))).hasMessage("EXPENSE_RECOVERY_LINKED");
		banking.cancelExpense(user, property, bank.expense().id());
		assertThatThrownBy(() -> banking.upload(user, property, file, selection)).hasMessage("EXPENSE_REVISION_CONFLICT");
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.externals()).isEmpty();
		assertThat(after.incomes()).singleElement().satisfies(value -> assertThat(value.available()).isEqualTo("1000"));
		banking.confirmExpense(user, property, bank.id(),
		    new BankingRequests.Expense("공동비", null, "AMOUNT", false, shares, null, false, 1));
		UUID replacement = cashBalances.workspace(user, property, "2026-10").externals().getFirst().id();
		assertThat(replacement).isNotEqualTo(original);
		cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), replacement, payment, "1000"));
		assertThat(count("external_settlement_links")).isEqualTo(2);
	}

	/** 미지급금의 지급 원본과 마감된 출금은 확정 취소로 유효 집계에서 빼지 않습니다. */
	@Test
	void bankExpenseCancellationRespectsPayableLinksAndClosing() {
		UUID cost = payables.workspace(user, property).accounts().stream()
		    .filter(value -> value.code().equals("802")).findFirst().orElseThrow().id();
		UUID payable = UUID.randomUUID(), link = UUID.randomUUID();
		payables.create(user, property, new PayableRequests.Create(payable, LocalDate.of(2026, 10, 1),
		    "청소비", "업체", null, cost, null, "30000"));
		UUID source = refundOutgoing("30000", "청소");
		var input = new BankingRequests.Expense("청소비", null, "PROPERTY", false, List.of(), "802");
		UUID expense = banking.confirmExpense(user, property, source, input).rows().getFirst().expense().id();
		payables.settle(user, property, payable, new PayableRequests.Settle(link, expense));
		assertThatThrownBy(() -> banking.cancelExpense(user, property, expense)).hasMessage("EXPENSE_PAYABLE_LINKED");
		payables.cancelPayment(user, property, payable, link);
		jdbc.update("""
		    insert into monthly_settlement_events(property_id,month,revision,request_id,action,actor_id,
		        actor_name_encrypted,acted_at,report_encrypted)
		    values (?,date '2026-10-01',1,?,'CLOSE',?,'actor',now(),'report')
		    """, property, UUID.randomUUID(), user);
		assertThatThrownBy(() -> banking.editExpense(user, property, expense,
		    new BankingRequests.EditExpense("802", input))).hasStackTraceContaining("Monthly settlement period locked");
		assertThatThrownBy(() -> banking.cancelExpense(user, property, expense))
		    .hasStackTraceContaining("Monthly settlement period locked");
		assertThat(banking.workspace(user, property).rows().getFirst().expense().id()).isEqualTo(expense);
		jdbc.update("""
		    insert into monthly_settlement_events(property_id,month,revision,request_id,action,actor_id,
		        actor_name_encrypted,acted_at,reason_encrypted)
		    values (?,date '2026-10-01',2,?,'REOPEN',?,'actor',now(),'reason')
		    """, property, UUID.randomUUID(), user);
		banking.cancelExpense(user, property, expense);
		assertThat(payables.workspace(user, property).items().getFirst().payments().getFirst().path())
		    .isEqualTo("/banking/transactions/" + source);
	}

	/** 기존 거래와 확정 지출이 있는 직전 스키마에 취소용 FK를 추가해도 원본 연결이 유지됩니다. */
	@Test
	void bankExpenseCancellationMigrationPreservesConfirmedSource() {
		UUID source = refundOutgoing("30000", "청소");
		var input = new BankingRequests.Expense("청소비", null, "PROPERTY", false, List.of());
		UUID expense = banking.confirmExpense(user, property, source, input).rows().getFirst().expense().id();
		String schema = "expense_cancel_" + UUID.randomUUID().toString().replace("-", "");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261205035922").load().migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "bank_accounts", "bank_transactions", "expenses"))
					copyPreviousTable(schema, table);
			});
			Flyway upgrade = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261220005227").load();
			assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
			upgrade.validate();
			assertThat(jdbc.queryForObject("select bank_transaction_id from " + schema
			    + ".expenses where id=? and canceled_bank_transaction_id is null", UUID.class, expense)).isEqualTo(source);

			// 기등록 확정은 새 수정 이력의 시작으로 유지하고 과거 재분류를 임의로 연결하지 않습니다.
			var correction = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261220025651").load();
			assertThat(correction.migrate().migrationsExecuted).isEqualTo(1);
			correction.validate();
			assertThat(jdbc.queryForObject("select bank_transaction_id from " + schema
			    + ".expenses where id=? and replaces_expense_id is null", UUID.class, expense)).isEqualTo(source);
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 별개 출금의 명시적 확인은 새 지출을 허용하지만 이미 확정한 두 지출의 병합은 거부합니다. */
	@Test
	void manualExpenseBankLinkAllowsExplicitSeparateExpenseAndRejectsConfirmedMerge() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, manual);
		UUID source = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,별도 비용,10000,0"), account);
		var request = new BankingRequests.Expense("별도 비용", null, "EQUAL", false, manual.allocations(), null, true);
		banking.confirmExpense(user, property, source, request);
		assertThatThrownBy(() -> banking.linkManualExpense(user, property, source, manual.id()))
		    .hasMessage("EXPENSE_BANK_LINK_CONFLICT");
		assertThat(count("expenses")).isEqualTo(2);
	}

	/** 동 없는 지출도 기존 ID를 유지하며 삭제 뒤 같은 파일 재시도는 원본·연결을 복구하지 않습니다. */
	@Test
	void manualExpenseBankLinkUploadRetryAfterDeletionKeepsManualPropertyExpense() {
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = new BankingRequests.ManualExpense(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15),
		    "10000", "청소비", null, "PROPERTY", List.of());
		banking.manualExpense(user, property, manual);
		var file = csv("거래일,적요,출금액,입금액\n2026-10-15,은행 출금,10000,0");
		var preview = banking.preview(user, property, file, account);
		var selection = new BankingRequests.Import(List.of(expenseLinkChoice(preview.rows().getFirst().id(), manual.id())), account);
		UUID source = banking.upload(user, property, file, selection).rows().getFirst().id();
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(source)));
		assertThat(banking.upload(user, property, file, selection).rows()).singleElement()
		    .satisfies(row -> assertThat(row.id()).isEqualTo(manual.id()));
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("expense_bank_links")).isEqualTo(1);
	}

	/** 서로 다른 두 은행 출금이 같은 수동 지출을 동시에 점유해도 하나만 연결할 수 있습니다. */
	@Test
	void manualExpenseBankLinkCompetingSourcesCannotShareExpense() throws Exception {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		var manual = manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "10000", targets);
		banking.manualExpense(user, property, manual);
		UUID first = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,청소1,10000,0"), account);
		UUID second = importPendingExpense(csv("거래일,적요,출금액,입금액\n2026-10-15,청소2,10000,0"), account);
		CountDownLatch start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<Boolean>> results = new ArrayList<>();
			for (UUID source : List.of(first, second))
				results.add(pool.submit(() -> {
					start.await();
					try {
						banking.linkManualExpense(user, property, source, manual.id());
						return true;
					} catch (BusinessException failure) {
						return false;
					}
				}));
			start.countDown();
			int succeeded = 0;
			for (Future<Boolean> result : results)
				if (result.get(15, TimeUnit.SECONDS))
					succeeded++;
			assertThat(succeeded).isEqualTo(1);
		}
		assertThat(count("expense_bank_links")).isEqualTo(1);
	}

	private UUID importPendingExpense(MockMultipartFile file, UUID account) {
		var preview = banking.preview(user, property, file, account);
		var result = banking.upload(user, property, file, new BankingRequests.Import(preview.rows().stream()
		    .map(row -> new BankingRequests.Selection(row.id(), null, null, null, null)).toList(), account));
		var pending = preview.rows().getFirst();
		return result.rows().stream().filter(row -> row.sourceType().equals("BANK_IMPORT")
		    && row.payer().equals(pending.payer()) && row.date().equals(pending.date()) && row.amount().equals(pending.amount()))
		    .findFirst().orElseThrow().id();
	}

	/** 직전 스키마의 활성·삭제 수동 지출과 배분을 보존한 채 새 연결 Migration만 적용합니다. */
	@Test
	void manualExpenseBankLinkMigrationPreservesExistingManualHistory() {
		List<UUID> targets = manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		UUID active = UUID.randomUUID(), deleted = UUID.randomUUID();
		banking.manualExpense(user, property,
		    manualExpenseRequest(active, account, LocalDate.of(2026, 10, 15), "10000", targets));
		banking.manualExpense(user, property,
		    manualExpenseRequest(deleted, account, LocalDate.of(2026, 10, 14), "20000", targets));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(), List.of(), List.of(deleted)));
		String schema = "expense_link_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		Flyway previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261120115540").load();
		previous.migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "expenses", "expense_allocations"))
					copyPreviousTable(schema, table);
			});
			var before = jdbc.queryForList("select * from " + schema + ".expenses order by id");
			var parts = jdbc.queryForList("select * from " + schema + ".expense_allocations order by id");
			Flyway upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261127045535").load();
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForList("select * from " + schema + ".expenses order by id")).isEqualTo(before);
			assertThat(jdbc.queryForList("select * from " + schema + ".expense_allocations order by id")).isEqualTo(parts);
			assertThat(jdbc.queryForObject("select count(*) from " + schema + ".expense_bank_links", Long.class)).isZero();
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	private BankingRequests.Selection expenseLinkChoice(UUID previewId, UUID expense) {
		return new BankingRequests.Selection(previewId, null, null, null, null, null, false, null, null, null, expense);
	}

	private BankingRequests.ManualExpense manualExpenseRequest(UUID id, UUID account, LocalDate date, String amount,
	    List<UUID> targets) {
		return new BankingRequests.ManualExpense(id, account, date, amount, "공용 청소비", "직접 등록", "EQUAL",
		    targets.stream().map(target -> new BankingRequests.Allocation(target, null, null, null)).toList());
	}

	/** 빈 종료 통장은 숨기고 사용 이력·종료일로 조회 범위를 판정합니다. */
	@Test
	void closedUnusedAccountIsHiddenEvenInClosingMonthAndStaleSelectionReturnsAll() {
		var unused = addAccount("004", "국민은행", "000111222333", "테스트");
		bankAccountSettings.close(user, property, unused.accountId(),
		    new BankAccountSettings.Close(unused.updatedAt()));
		var metadata = banking.workspace(user, property).accounts().stream()
		    .filter(a -> unused.accountId().equals(a.id())).findFirst().orElseThrow();
		assertThat(metadata.hasHistory()).isFalse();
		assertThat(metadata.closedOn()).isEqualTo(LocalDate.of(2026, 10, 15));
		var view = cashBalances.workspace(user, property, "2026-10", unused.accountId());
		assertThat(view.accountId()).isNull();
		assertThat(view.accounts()).noneMatch(a -> a.id().equals(unused.accountId()));
		assertThat(bankAccountSettings.detail(user, property, unused.accountId()).status()).isEqualTo("CLOSED");
	}

	/** 초기 잔고만 등록한 계좌는 입출금 사용 이력이 아니므로 생성 전 월과 빈 종료 월 모두 숨깁니다. */
	@Test
	void openingOnlyClosedAccountDoesNotBecomeVisibleBeforeCreationOrInClosingMonth() {
		List<UUID> targets = manualIncomeBuildings();
		var saved = addAccount("004", "국민은행", "000111222333", "정리된 통장");
		var account = saved.accountId();
		closedAccountOpenings(account, targets, "0", "0");
		cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account, LocalDate.of(2026, 9, 30), "0", 0L));
		bankAccountSettings.close(user, property, account, new BankAccountSettings.Close(saved.updatedAt()));
		assertThat(cashBalances.workspace(user, property, "2026-10").accounts()).noneMatch(a -> account.equals(a.id()));
		assertThat(cashBalances.workspace(user, property, "2026-11").accounts()).noneMatch(a -> account.equals(a.id()));
		assertThat(cashBalances.workspace(user, property, "2026-09", account).accountId()).isNull();
		assertThat(cashBalances.workspace(user, property, "2026-08", account).accountId()).isNull();
		var meta = banking.workspace(user, property).accounts().stream().filter(a -> account.equals(a.id())).findFirst()
		    .orElseThrow();
		assertThat(meta.availableFrom()).isEqualTo(LocalDate.of(2026, 10, 15));
		assertThat(meta.hasHistory()).isFalse();
		assertThat(jdbc.queryForObject("select count(*) from building_cash_openings where bank_account_id=?",
		    Long.class, account)).isEqualTo(2);
	}

	/** 초기 금액만 있는 빈 종료 계좌는 숨기고 실제 입출금 이후 확인 불가 잔액은 보존합니다. */
	@Test
	void openingOnlyClosedAccountsAreHiddenButUsedAccountWithUnknownBalanceRemains() {
		List<UUID> targets = manualIncomeBuildings();
		var remaining = addAccount("004", "국민은행", "000111222333", "잔액 있음");
		closedAccountOpenings(remaining.accountId(), targets, "50000", "0");
		bankAccountSettings.close(user, property, remaining.accountId(),
		    new BankAccountSettings.Close(remaining.updatedAt()));
		var offset = addAccount("088", "신한은행", "000111222444", "동별 상계");
		closedAccountOpenings(offset.accountId(), targets, "100", "-100");
		cashBalances.saveAccountOpening(user, property, new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		    offset.accountId(), LocalDate.of(2026, 9, 30), "0", 0L));
		bankAccountSettings.close(user, property, offset.accountId(),
		    new BankAccountSettings.Close(offset.updatedAt()));
		var unknown = addAccount("020", "우리은행", "000111222555", "확인 필요");
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "1000", unknown.accountId(), "OTHER", "관리단", "기타 입금", null, null));
		bankAccountSettings.close(user, property, unknown.accountId(),
		    new BankAccountSettings.Close(unknown.updatedAt()));
		assertThat(cashBalances.workspace(user, property, "2026-11").accounts()).extracting(a -> a.id())
		    .contains(unknown.accountId()).doesNotContain(remaining.accountId(), offset.accountId());
	}

	/** 잔액 0원이라도 외부 미회수금이 있으면 남기고 회수가 완료된 다음 조회부터 숨깁니다. */
	@Test
	void closedZeroBalanceAccountRemainsUntilExternalRecoveryFinishes() {
		List<UUID> targets = manualIncomeBuildings();
		var saved = addAccount("004", "국민은행", "000111222333", "외부 정산");
		var account = saved.accountId();
		closedAccountOpenings(account, targets, "0", "0");
		cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account, LocalDate.of(2026, 9, 30), "0", 0L));
		banking.manualExpense(user, property,
		    new BankingRequests.ManualExpense(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "1000", "외부 비용",
		        null, "AMOUNT", List.of(new BankingRequests.Allocation(null, "외부 관리단", "1000", null))));
		UUID income = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(income, null, LocalDate.of(2026, 10, 15), "1000",
		    account, "OTHER", "외부 관리단", "분담금", null, null));
		bankAccountSettings.close(user, property, account, new BankAccountSettings.Close(saved.updatedAt()));
		var before = cashBalances.workspace(user, property, "2026-11", account);
		assertThat(before.accountId()).isEqualTo(account);
		assertThat(before.accounts().stream().filter(a -> account.equals(a.id())).findFirst().orElseThrow()
		    .calculatedBalance()).isEqualTo("0");
		var external = before.externals().getFirst();
		cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), external.id(), income, "1000"));
		var after = cashBalances.workspace(user, property, "2026-11", account);
		assertThat(after.accountId()).isNull();
		assertThat(after.accounts()).noneMatch(a -> account.equals(a.id()));
	}

	private void closedAccountOpenings(UUID account, List<UUID> targets, String first, String second) {
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(new BankingBalanceRequests.OpeningPart(targets.getFirst(), first),
		            new BankingBalanceRequests.OpeningPart(targets.getLast(), second)),
		        account));
	}

	/** 10만원 미지급 발생 후 4만·6만원 지급을 연결해도 비용은 한 번, 현금은 실제 출금만 반영합니다. */
	@Test
	void payablePartialPaymentsRecognizeCostOnceAndKeepCashAndCancellationAudit() {
		UUID bank = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(bank, "200000");
		var workspace = payables.workspace(user, property);
		UUID cost = workspace.accounts().stream().filter(value -> value.code().equals("802")).findFirst().orElseThrow().id();
		UUID payable = UUID.randomUUID();
		var request = new PayableRequests.Create(payable, LocalDate.of(2026, 10, 1), "10월 청소 용역비", "청소 업체", "청구서 확인",
			cost, null, "100000");
		payables.create(user, property, request);
		payables.create(user, property, request);
		assertThat(count("payable_expenses")).isEqualTo(1);
		assertThat(count("expenses")).isZero();
		assertThat(payableCost()).isEqualByComparingTo("100000");
		assertThat(cashBalances.workspace(user, property, "2026-10", bank).accounts().getFirst().calculatedBalance()).isEqualTo("200000");
		UUID firstExpense = UUID.randomUUID();
		banking.manualExpense(user, property, new BankingRequests.ManualExpense(firstExpense, bank, LocalDate.of(2026, 10, 10),
			"40000", "청소비", "실제 1차 지급", "PROPERTY", List.of(), "802"));
		UUID firstLink = UUID.randomUUID();
		var payment = new PayableRequests.Settle(firstLink, firstExpense);
		payables.settle(user, property, payable, payment);
		payables.settle(user, property, payable, payment);
		assertThat(count("payable_settlements")).isEqualTo(1);
		assertThat(payables.workspace(user, property).items().getFirst().remaining()).isEqualTo("60000");
		assertThat(payableCost()).isEqualByComparingTo("100000");
		assertThatThrownBy(() -> jdbc.update("update expenses set deleted_at=now(),deleted_by=? where id=?", user, firstExpense))
			.isInstanceOf(DataAccessException.class);
		UUID secondExpense = UUID.randomUUID();
		banking.manualExpense(user, property, new BankingRequests.ManualExpense(secondExpense, bank, LocalDate.of(2026, 10, 15),
			"60000", "청소비", "실제 2차 지급", "PROPERTY", List.of(), "802"));
		UUID secondLink = UUID.randomUUID();
		payables.settle(user, property, payable, new PayableRequests.Settle(secondLink, secondExpense));
		assertThat(payables.workspace(user, property).items().getFirst().remaining()).isEqualTo("0");
		assertThat(payableCost()).isEqualByComparingTo("100000");
		assertThat(count("expenses")).isEqualTo(2);
		assertThat(count("bank_transactions")).isZero();
		assertThat(cashBalances.workspace(user, property, "2026-10", bank).accounts().getFirst().calculatedBalance()).isEqualTo("100000");
		UUID cashAccount = incomeStatements.get(user, property, "2026-10", "2026-10", null).accounts().stream()
			.filter(value -> "BANK".equals(value.systemKey())).findFirst().orElseThrow().id();
		var bankLedger = accountLedger.get(user, property, "2026-10", "2026-10", null, cashAccount);
		assertThat(bankLedger.bankBalances()).singleElement().satisfies(value -> {
			assertThat(value.openingBalance()).isEqualTo("200000");
			assertThat(value.income()).isEqualTo("0");
			assertThat(value.expense()).isEqualTo("100000");
			assertThat(value.closingBalance()).isEqualTo("100000");
		});
		assertThat(bankLedger.rows()).extracting(row -> row.cashBalance().ledgerBalance()).containsExactly("100000", "160000");
		UUID payableAccount = jdbc.queryForObject("select payable_account_id from payable_expenses where id=?", UUID.class, payable);
		var ledger = accountLedger.get(user, property, "2026-10", "2026-10", null, payableAccount);
		assertThat(ledger.supported()).isTrue();
		assertThat(ledger.rows()).extracting(row -> row.entry().amount()).containsExactly("-60000", "-40000", "100000");
		assertThat(ledger.rows()).extracting(row -> row.cumulativeAmount()).containsExactly("0", "60000", "100000");
		assertThatThrownBy(() -> payables.cancel(user, property, payable)).isInstanceOf(AccountingException.class);
		payables.cancelPayment(user, property, payable, firstLink);
		assertThat(payables.workspace(user, property).items().getFirst().remaining()).isEqualTo("40000");
		assertThat(payableCost()).isEqualByComparingTo("140000");
		payables.cancelPayment(user, property, payable, secondLink);
		payables.cancel(user, property, payable);
		assertThat(payables.workspace(user, property).items().getFirst().status()).isEqualTo("CANCELED");
		assertThat(payables.workspace(user, property).items().getFirst().remaining()).isEqualTo("0");
		assertThat(payableCost()).isEqualByComparingTo("100000");
		assertThat(accountLedger.get(user, property, "2026-10", "2026-10", null, payableAccount).rows()).isEmpty();
	}

	/** 잔액 초과·이전 날짜·다른 과목의 지급은 원본과 연결을 바꾸지 않고 거부합니다. */
	@Test
	void payableRejectsOverpaymentAndChangedReplayWithoutPartialWrites() {
		UUID bank = bankAccountSettings.read(user, property).accountId();
		UUID cost = payables.workspace(user, property).accounts().stream().filter(value -> value.code().equals("802")).findFirst().orElseThrow().id();
		UUID payable = UUID.randomUUID();
		payables.create(user, property, new PayableRequests.Create(payable, LocalDate.of(2026, 10, 10), "청소비", "업체", null, cost, null, "10000"));
		UUID expense = UUID.randomUUID();
		banking.manualExpense(user, property, new BankingRequests.ManualExpense(expense, bank, LocalDate.of(2026, 10, 15),
			"20000", "청소비", null, "PROPERTY", List.of(), "802"));
		assertThatThrownBy(() -> payables.settle(user, property, payable, new PayableRequests.Settle(UUID.randomUUID(), expense)))
			.isInstanceOf(AccountingException.class).hasMessage("PAYABLE_PAYMENT_EXCEEDS_REMAINING");
		assertThatThrownBy(() -> payables.create(user, property, new PayableRequests.Create(payable, LocalDate.of(2026, 10, 10),
			"청소비", "다른 업체", null, cost, null, "10000"))).isInstanceOf(AccountingException.class).hasMessage("PAYABLE_REQUEST_CONFLICT");
		assertThat(count("payable_settlements")).isZero();
		assertThat(payables.workspace(user, property).items().getFirst().remaining()).isEqualTo("10000");
	}

	private BigDecimal payableCost() {
		return incomeStatements.get(user, property, "2026-10", "2026-10", null).records().stream()
			.filter(value -> value.group().endsWith("Expense")).map(value -> new BigDecimal(value.amount()))
			.reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	@TestConfiguration
	static class TestBeans {
		@Bean
		LettuceConnectionFactory invitationRedisConnectionFactory() {
			return new LettuceConnectionFactory("127.0.0.1", REDIS.port());
		}

		@Bean
		StringRedisTemplate invitationRedis(
		    LettuceConnectionFactory factory) {
			return new StringRedisTemplate(factory);
		}

		@Bean
		MutableClock clock() {
			return new MutableClock(Instant.now());
		}

		@Bean
		ObjectMapper mapper() {
			return JsonMapper.builder().build();
		}

		@Bean
		Validator validator() {
			return Validation.buildDefaultValidatorFactory().getValidator();
		}

		@Bean
		AccountNumberSecurity accountSecurity() {
			return new AccountNumberSecurity(RegistrationTestKeys.accountProperties());
		}

		@Bean
		PhoneSecurity phoneSecurity() {
			byte[] encryption = new byte[32], hmac = new byte[32];
			var random = new SecureRandom();
			random.nextBytes(encryption);
			random.nextBytes(hmac);
			return new PhoneSecurity(new PhoneSecurityProperties("v1",
			    Map.of("v1", Base64.getEncoder().encodeToString(encryption)),
			    Base64.getEncoder().encodeToString(hmac)));
		}

		@Bean
		InvitationCodeSecurity invitationCodeSecurity() {
			return new InvitationCodeSecurity(
			    RegistrationTestKeys.accountProperties());
		}

		@Bean
		PaymentTextSecurity paymentSecurity() {
			return new PaymentTextSecurity(RegistrationTestKeys.accountProperties());
		}

		@Bean
		RegistrationFingerprint fingerprints(ObjectMapper mapper) {
			return new RegistrationFingerprint(RegistrationTestKeys.fingerprintProperties(), mapper);
		}
	}

	/** 두 버전에 공통인 컬럼만 복사해 새 컬럼은 주입하지 않고 제거된 옛 선택 컬럼은 기본값을 사용합니다. */
	private void copyPreviousTable(String schema, String table) {
		String columns = jdbc.queryForObject("""
		    select string_agg(quote_ident(old.column_name),',' order by old.ordinal_position)
		    from information_schema.columns old
		    where old.table_schema=? and old.table_name=?
		      and exists (select 1 from information_schema.columns current
		                  where current.table_schema='public' and current.table_name=old.table_name
		                    and current.column_name=old.column_name)
		    """, String.class, schema, table);
		jdbc.execute(
		    "insert into " + schema + "." + table + "(" + columns + ") select " + columns + " from public." + table);
	}

	/** 취소된 수동 수납은 원래 취소 상태·사유·충당 이력을 보존하고 삭제 감사만 한 번 추가합니다. */
	@Test
	void canceledUnlinkedManualReceiptCanBeDeletedWithBankTransactionsWithoutLosingHistory() {
		UUID manual = manual("5000");
		service.confirm(user, property, manual, new PaymentRequests.Confirm(unit, null, null));
		service.cancel(user, property, manual, "오입력 정정");
		String reason = jdbc.queryForObject("select cancel_reason_encrypted from payments where id=?", String.class,
		    manual);
		var imported = service.importFile(user, property, bank("미확인입금", "6000")).payments().stream()
		    .filter(p -> "BANK_IMPORT".equals(p.source())).findFirst().orElseThrow();
		UUID original = imported.bankTransactionId();
		var selected = new BankingRequests.DeleteMany(List.of(original),
		    List.of(manual));
		banking.deleteMany(user, property, selected);
		banking.deleteMany(user, property, selected);
		assertThat(service.workspace(user, property).payments())
		    .noneMatch(p -> p.id().equals(manual) || p.id().equals(imported.id()));
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, manual))
		    .isEqualTo("CANCELED");
		assertThat(jdbc.queryForObject("select cancel_reason_encrypted from payments where id=?", String.class, manual))
		    .isEqualTo(reason);
		assertThat(jdbc.queryForObject("select deleted_by from payments where id=?", UUID.class, manual))
		    .isEqualTo(user);
		assertThat(jdbc.queryForObject("select count(*) from payment_events where payment_id=? and action='DELETED'",
		    Long.class, manual)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from payment_events where payment_id=? and action='CANCELED'",
		    Long.class, manual)).isEqualTo(1);
		assertThat(jdbc.queryForObject(
		    "select count(*) from payment_allocations where payment_id=? and status='ACTIVE'", Long.class, manual))
		    .isZero();
		assertThat(jdbc.queryForObject("select deleted_at is not null from bank_transactions where id=?", Boolean.class,
		    original)).isTrue();
	}

	/** 확정 수동 입금은 충당·선입금과 함께 제외하며 잘못 섞은 은행 수납 ID는 전체를 롤백합니다. */
	@Test
	void mixedBankDeletionCancelsConfirmedManualAndRejectsBankReceiptIdsAtomically() {
		UUID manual = manual("150000");
		service.confirm(user, property, manual, new PaymentRequests.Confirm(unit, null, null));
		assertThat(jdbc.queryForObject(
		    "select count(*) from payment_allocations where payment_id=? and status='ACTIVE'", Long.class, manual))
		    .isPositive();
		var imported = service.importFile(user, property, bank("미확인입금", "6000")).payments().stream()
		    .filter(p -> "BANK_IMPORT".equals(p.source())).findFirst().orElseThrow();
		UUID original = imported.bankTransactionId();
		assertThatThrownBy(() -> banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(original),
		        List.of(manual, imported.id()))))
		    .isInstanceOf(BusinessException.class).extracting(e -> ((BusinessException) e).code())
		    .isEqualTo("PAYMENT_DELETE_NOT_ALLOWED");
		assertThat(
		    jdbc.queryForObject("select deleted_at is null from bank_transactions where id=?", Boolean.class, original))
		    .isTrue();
		assertThat(jdbc.queryForObject("select deleted_at is null from payments where id=?", Boolean.class, manual))
		    .isTrue();
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, manual))
		    .isEqualTo("CONFIRMED");

		var selected = new BankingRequests.DeleteMany(List.of(original),
		    List.of(manual));
		banking.deleteMany(user, property, selected);
		banking.deleteMany(user, property, selected);
		assertThat(service.workspace(user, property).payments())
		    .noneMatch(p -> p.id().equals(manual) || p.id().equals(imported.id()));
		assertThat(jdbc.queryForObject("select status from payments where id=?", String.class, manual))
		    .isEqualTo("CANCELED");
		assertThat(jdbc.queryForObject(
		    "select count(*) from payment_allocations where payment_id=? and status='ACTIVE'", Long.class, manual))
		    .isZero();
		assertThat(jdbc.queryForObject("select count(*) from payment_events where payment_id=? and action='CANCELED'",
		    Long.class, manual)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from payment_events where payment_id=? and action='DELETED'",
		    Long.class, manual)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select deleted_by from payments where id=?", UUID.class, manual))
		    .isEqualTo(user);
		assertThat(jdbc.queryForObject("select deleted_at is not null from bank_transactions where id=?", Boolean.class,
		    original)).isTrue();
	}

	/** 계좌 수·용도를 고정하지 않고 같은 은행의 여러 통장과 자유 별칭·앞자리 0을 보존합니다. */
	@Test
	void managesDynamicAccountsAndPreservesHistoryWhenPrimaryChangesAndCloses() {
		var first = bankAccountSettings.read(user, property);
		UUID manual = manual("5000");
		var second = addAccount("090", "카카오뱅크", "000123456789", "공사비 임시 보관");
		for (int index = 0; index < 4; index++)
			addAccount("090", "카카오뱅크", "00012345678" + index, "자유 용도 " + index);
		assertThat(bankAccountSettings.list(user, property)).hasSize(6).filteredOn(a -> a.isPrimary()).hasSize(1);
		assertThat(second.accountNumber()).isEqualTo("000123456789");
		var promote = new BankAccountSettings.Save(second.accountId(),
		    second.updatedAt(), second.bankCode(), second.bankName(), second.accountNumber(), second.holderName(),
		    second.alias(), true, first.accountId());
		var primary = bankAccountSettings.save(user, property, promote);
		assertThat(primary.isPrimary()).isTrue();
		assertThat(bankAccountSettings.save(user, property, promote)).isEqualTo(primary);
		assertThat(jdbc.queryForObject("select bank_account_id from payments where id=?", UUID.class, manual))
		    .isEqualTo(first.accountId());
		assertThatThrownBy(() -> bankAccountSettings.close(user, property, primary.accountId(),
		    new BankAccountSettings.Close(primary.updatedAt()))).isInstanceOfSatisfying(
		        BusinessException.class, e -> assertThat(e.code()).isEqualTo("BANK_ACCOUNT_PRIMARY_REQUIRED"));
		var old = bankAccountSettings.list(user, property).stream().filter(a -> a.accountId().equals(first.accountId()))
		    .findFirst().orElseThrow();
		var closed = bankAccountSettings.close(user, property, old.accountId(),
		    new BankAccountSettings.Close(old.updatedAt()));
		assertThat(closed.status()).isEqualTo("CLOSED");
		assertThat(bankAccountSettings.list(user, property)).hasSize(6);
		assertThat(service.workspace(user, property).payments())
		    .anyMatch(p -> p.id().equals(manual) && p.accountId().equals(old.accountId()));
		assertThatThrownBy(() -> banking.preview(user, property, bank("김대표", "5000"), old.accountId()))
		    .isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> bankAccountSettings.save(user, property,
		    new BankAccountSettings.Save(UUID.randomUUID(), null, "090", "카카오뱅크",
		        second.accountNumber(), "예시", null, false, primary.accountId())))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("BANK_ACCOUNT_DUPLICATE"));
	}

	/** 같은 시각에 등록한 통장도 초기 입력 순서를 보존하고 기본 전환·이름 정정 뒤에도 모든 조회 순서가 같습니다. */
	@Test
	void accountRegistrationOrderIsPreservedAcrossSettingsPaymentsTransactionsAndBalances() {
		var draft = RegistrationFixtures.request(UUID.randomUUID(), false);
		var input = new PropertyRegistrationRequest(draft.requestId(),
		    draft.basicInfo(), draft.buildings(), draft.units(),
		    List.of(
		        new PropertyRegistrationRequest.BankAccountInput("088", "신한은행",
		            "111122223333", "관리단", false),
		        new PropertyRegistrationRequest.BankAccountInput("090", "카카오뱅크",
		            "444455556666", "관리단", true)),
		    draft.feeItems(), draft.administrator(), draft.openingBalances(), draft.residents());
		var target = registration.register(user, input).response().property().id();
		List<BankAccountSettings.Response> initial = bankAccountSettings.list(user, target);
		assertThat(initial).extracting(a -> a.bankName()).containsExactly("신한은행", "카카오뱅크");
		var primary = initial.getLast();
		var third = bankAccountSettings.save(user, target, new BankAccountSettings.Save(
		    UUID.randomUUID(), null, "020", "우리은행", "777788889999", "관리단", "새 통장", true, primary.accountId()));
		List<UUID> expected = List.of(initial.getFirst().accountId(), primary.accountId(), third.accountId());
		assertThat(bankAccountSettings.list(user, target)).extracting(a -> a.accountId())
		    .containsExactlyElementsOf(expected);
		assertThat(service.workspace(user, target).accounts()).extracting(a -> a.id())
		    .containsExactlyElementsOf(expected);
		assertThat(banking.workspace(user, target).accounts()).extracting(a -> a.id())
		    .containsExactlyElementsOf(expected);
		assertThat(cashBalances.workspace(user, target, "2026-10").accounts()).extracting(a -> a.id())
		    .containsExactlyElementsOf(expected);
		var second = bankAccountSettings.list(user, target).get(1);
		bankAccountSettings.close(user, target, second.accountId(),
		    new BankAccountSettings.Close(second.updatedAt()));
		assertThat(bankAccountSettings.list(user, target)).extracting(a -> a.accountId())
		    .containsExactlyElementsOf(expected);
		assertThat(jdbc.queryForList(
		    "select registration_order from bank_accounts where property_id=? order by registration_order",
		    Integer.class, target)).containsExactly(0, 1, 2);
	}

	/** 같은 생성 ID 재시도는 중복 저장하지 않고 다른 대상·오래된 버전·다른 관리자의 기본 전환은 거부합니다. */
	@Test
	void accountWritesAreIdempotentAndRejectStaleOrForeignRequests() {
		var primary = bankAccountSettings.read(user, property);
		UUID id = UUID.randomUUID();
		var request = new BankAccountSettings.Save(id, null, "090", "카카오뱅크",
		    "00011112222", "관리단", "예비", false, primary.accountId());
		var account = bankAccountSettings.save(user, property, request);
		assertThat(bankAccountSettings.save(user, property, request)).isEqualTo(account);
		var renamed = bankAccountSettings.save(user, property,
		    new BankAccountSettings.Save(id, account.updatedAt(), account.bankCode(),
		        account.bankName(), account.accountNumber(), account.holderName(), "변경한 별칭", false,
		        primary.accountId()));
		assertThatThrownBy(() -> bankAccountSettings.save(user, property,
		    new BankAccountSettings.Save(id, account.updatedAt(), account.bankCode(),
		        account.bankName(), account.accountNumber(), account.holderName(), "오래된 변경", false,
		        primary.accountId())))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("BANK_ACCOUNT_CONFLICT"));
		bankAccountSettings.save(user, property,
		    new BankAccountSettings.Save(id, renamed.updatedAt(), renamed.bankCode(),
		        renamed.bankName(), renamed.accountNumber(), renamed.holderName(), renamed.alias(), true,
		        primary.accountId()));
		assertThatThrownBy(() -> bankAccountSettings.save(user, property,
		    new BankAccountSettings.Save(UUID.randomUUID(), null, "004", "국민은행",
		        "00033334444", "관리단", null, true, primary.accountId())))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("BANK_ACCOUNT_CONFLICT"));
		var other = registration.register(user, RegistrationFixtures.request(UUID.randomUUID(), false)).response()
		    .property().id();
		assertThatThrownBy(() -> banking.preview(user, other, bank("김대표", "5000"), id))
		    .isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> bankAccountSettings.save(user, other,
		    new BankAccountSettings.Save(id, renamed.updatedAt(), renamed.bankCode(),
		        renamed.bankName(), renamed.accountNumber(), renamed.holderName(), renamed.alias(), false,
		        bankAccountSettings.read(user, other).accountId())))
		    .isInstanceOf(BusinessException.class);
		jdbc.update("update property_members set role='RESIDENT' where property_id=? and user_id=?", property, user);
		assertThatThrownBy(() -> bankAccountSettings.list(user, property)).isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> bankAccountSettings.save(user, property, request)).isInstanceOf(AuthException.class);
	}

	/** 같은 파일도 통장별로 중복을 판정하며 세대 수납과 동별 보유금은 전체 통장에서 한 번씩 합산합니다. */
	@Test
	void importsIdenticalRowsIndependentlyPerAccountAndCombinesHouseholdAndBuildingCash() {
		UUID building = UUID.randomUUID();
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())",
		    building, property, "102동");
		jdbc.update("update units set building_id=? where id=?", building, unit);
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 10, 1),
		        List.of(new BankingBalanceRequests.OpeningPart(building, "0"))));
		var first = bankAccountSettings.read(user, property);
		var second = addAccount("090", "카카오뱅크", "000123456789", "자유 통장");
		var source = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,30000,100000");
		for (UUID account : List.of(first.accountId(), second.accountId())) {
			var file = account.equals(second.accountId()) ? kakaoFile(source) : source;
			var preview = banking.preview(user, property, file, account);
			assertThat(preview.rows()).hasSize(1).allMatch(row -> row.accountId().equals(account));
			banking.upload(user, property, file,
			    new BankingRequests.Import(preview.rows().stream().map(
			        r -> new BankingRequests.Selection(r.id(), unit, null, null, null))
			        .toList(), account));
			assertThat(banking.preview(user, property, file, account).duplicateCount()).isEqualTo(1);
		}
		assertThat(
		    jdbc.queryForObject("select count(*) from bank_transactions where property_id=?", Long.class, property))
		    .isEqualTo(2);
		assertThat(service.workspace(user, property).payments()).hasSize(2)
		    .allMatch(p -> p.status().equals("CONFIRMED"));
		var balances = cashBalances.workspace(user, property, "2026-10");
		assertThat(balances.accounts()).hasSize(2).allMatch(a -> a.balance().equals("100000"));
		assertThat(balances.bankBalance()).isEqualTo("200000");
		assertThat(balances.buildings()).singleElement().satisfies(b -> {
			assertThat(b.income()).isEqualTo("60000");
			assertThat(b.balance()).isEqualTo("60000");
		});
		UUID manual = UUID.randomUUID();
		service.manual(user, property,
		    new PaymentRequests.Manual(manual, unit, LocalDate.of(2026, 10, 15), "7000", second.accountId()));
		assertThat(jdbc.queryForObject("select bank_account_id from payments where id=?", UUID.class, manual))
		    .isEqualTo(second.accountId());
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings().getFirst().income())
		    .isEqualTo("60000");
	}

	/** 새 통장·잔액 미제공 거래는 전체 은행 합계를 미확인으로 두고 다른 계좌의 예전 잔액으로 숨기지 않습니다. */
	@Test
	void unknownAccountBalanceNeverBecomesZeroOrReusesAnotherAccountsBalance() {
		var first = bankAccountSettings.read(user, property);
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,김대표,0,30000,100000");
		var preview = banking.preview(user, property, file, first.accountId());
		banking.upload(user, property, file,
		    new BankingRequests.Import(preview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(), unit, null, null, null))
		        .toList(), first.accountId()));
		var second = addAccount("090", "카카오뱅크", "000123456789", null);
		var balances = cashBalances.workspace(user, property, "2026-10");
		assertThat(balances.bankBalance()).isNull();
		assertThat(balances.accounts()).hasSize(2)
		    .anyMatch(a -> a.id().equals(second.accountId()) && a.balance() == null);
	}

	/** 서로 다른 확인일을 현재 잔액처럼 더하지 않고 실제 미대사 이체를 반영해 전체 자금을 보존합니다. */
	@Test
	void transferUpdatesObservedAccountWithoutIndependentOpeningAndPreservesMoneyOnCancel() {
		clock.set(Instant.parse("2026-11-06T00:00:00Z"));
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		var priorFile = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-24 09:00:00,이전 거래,1000,0,1522910"));
		var prior = banking.preview(user, property, priorFile, second).rows().getFirst();
		banking.upload(user, property, priorFile, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(prior.id(), null, null, null, null)), second));
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-11-01 16:56:52,예비비 이동,0,1523016,2087030");
		var preview = banking.preview(user, property, file, first).rows().getFirst();
		var posted = banking.upload(user, property, file, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(preview.id(), null, null, null, null, null, true, second, null)), first));
		UUID transfer = posted.rows().stream().filter(row -> row.accountId().equals(first)).findFirst().orElseThrow().transferId();
		balanceChecks.create(user, property, new BankBalanceCheckRequests.Create(UUID.randomUUID(), first,
		    "2087030", OffsetDateTime.parse("2026-11-05T12:00:00+09:00"), "BANK_APP", null));
		var accounts = cashBalances.workspace(user, property, "2026-11").accounts();
		assertThat(accounts.stream().filter(row -> row.id().equals(first)).findFirst().orElseThrow().calculatedBalance()).isEqualTo("2087030");
		assertThat(accounts.stream().filter(row -> row.id().equals(second)).findFirst().orElseThrow()).satisfies(row -> {
			assertThat(row.balance()).isEqualTo("1522910");
			assertThat(row.calculatedBalance()).isEqualTo("-106");
			assertThat(row.calculationSource()).isEqualTo("TRANSACTION_LEDGER");
		});
		assertThat(accounts.stream().map(row -> new BigDecimal(row.calculatedBalance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2086924");
		UUID manual = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(manual, null, LocalDate.of(2026,11,1), "106", second,
		    "OTHER", "예금 이자", "예금 이자", null, null));
		var withManual = cashBalances.workspace(user, property, "2026-11").accounts();
		assertThat(withManual.stream().filter(row -> row.id().equals(second)).findFirst().orElseThrow().calculatedBalance()).isEqualTo("0");
		assertThat(withManual.stream().map(row -> new BigDecimal(row.calculatedBalance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2087030");
		banking.cancelTransfer(user, property, transfer);
		var canceled = cashBalances.workspace(user, property, "2026-11").accounts();
		assertThat(canceled.stream().filter(row -> row.id().equals(first)).findFirst().orElseThrow().calculatedBalance()).isEqualTo("564014");
		assertThat(canceled.stream().filter(row -> row.id().equals(second)).findFirst().orElseThrow().calculatedBalance()).isEqualTo("1523016");
		assertThat(canceled.stream().map(row -> new BigDecimal(row.calculatedBalance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2087030");
	}

	/** 수동 동별 보유금의 기준일이 은행 자료보다 최신이면 출처와 무관하게 그 금액으로 이체를 계산합니다. */
	@Test
	void latestManualBuildingBalanceDrivesAccountTransferAndWholePropertyMoney() {
		clock.set(Instant.parse("2026-10-31T00:00:00Z"));
		List<UUID> owned = manualIncomeBuildings();
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,10,31), List.of(
		    new BankingBalanceRequests.OpeningPart(owned.getFirst(), "300000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "264014")), first));
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,10,31), List.of(
		    new BankingBalanceRequests.OpeningPart(owned.getFirst(), "1000000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "523016")), second));
		clock.set(Instant.parse("2026-11-06T00:00:00Z"));
		var priorFile = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-24 09:00:00,이전 거래,1000,0,1522910"));
		var prior = banking.preview(user, property, priorFile, second).rows().getFirst();
		banking.upload(user, property, priorFile, new BankingRequests.Import(List.of(new BankingRequests.Selection(prior.id(), null, null, null, null)), second));
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-11-01 16:56:52,예비비 이동,0,1523016,2087030");
		var preview = banking.preview(user, property, file, first).rows().getFirst();
		var parts = List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "1000000"), new BankingRequests.TransferAllocation(owned.getLast(), "523016"));
		var saved = banking.upload(user, property, file, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(preview.id(), null, null, null, null, null, true, second, null, parts)), first));
		UUID transfer = saved.rows().stream().filter(row -> first.equals(row.accountId())).findFirst().orElseThrow().transferId();
		var view = cashBalances.workspace(user, property, "2026-11");
		assertThat(view.accounts().stream().filter(row -> second.equals(row.id())).findFirst().orElseThrow()).satisfies(row -> {
			assertThat(row.calculatedBalance()).isEqualTo("0");
			assertThat(row.confirmation().source()).isEqualTo("BUILDING_OPENING");
		});
		assertThat(view.accounts().stream().map(row -> new BigDecimal(row.calculatedBalance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2087030");
		assertThat(view.buildings().stream().map(row -> new BigDecimal(row.balance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2087030");
		banking.cancelTransfer(user, property, transfer);
		var reverted = cashBalances.workspace(user, property, "2026-11");
		assertThat(reverted.accounts().stream().filter(row -> second.equals(row.id())).findFirst().orElseThrow().calculatedBalance()).isEqualTo("1523016");
		assertThat(reverted.accounts().stream().filter(row -> first.equals(row.id())).findFirst().orElseThrow().calculatedBalance()).isEqualTo("564014");
	}

	/** 하나의 이체가 양쪽 통장·동별 소유금에 함께 반영되고 취소하면 전부 함께 원복됩니다. */
	@Test
	void transferMovesSelectedBuildingOwnershipAndCancellationRevertsBothAccounts() {
		List<UUID> owned = manualIncomeBuildings();
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "100000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
		    new BankingBalanceRequests.OpeningPart(owned.getFirst(), "70000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "30000")), first));
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
		    new BankingBalanceRequests.OpeningPart(owned.getFirst(), "20000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "80000")), second));
		UUID source = transferFile(first, "EXPENSE", "10000", "90000");
		UUID transfer = UUID.randomUUID();
		List<BankingRequests.TransferAllocation> parts = List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "6000"),
		    new BankingRequests.TransferAllocation(owned.getLast(), "4000"));
		var saved = banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(transfer, source, second, parts));
		assertThat(saved.rows().stream().filter(row -> row.transferId() != null)).allMatch(row -> row.transferAllocations().size() == 2);
		assertOwned(first, owned.getFirst(), "64000");
		assertOwned(first, owned.getLast(), "26000");
		assertOwned(second, owned.getFirst(), "26000");
		assertOwned(second, owned.getLast(), "84000");
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings().stream().map(row -> new BigDecimal(row.balance())).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("200000");
		assertThat(count("expenses")).isZero();
		assertThat(count("payments")).isZero();
		banking.allocateTransfer(user, property, transfer, new BankingRequests.TransferAllocations(parts));
		assertThat(count("bank_transfer_allocations")).isEqualTo(2);
		assertThatThrownBy(() -> banking.allocateTransfer(user, property, transfer, new BankingRequests.TransferAllocations(List.of(
		    new BankingRequests.TransferAllocation(owned.getFirst(), "10000")))))
		    .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_ALLOCATION_CONFLICT"));
		banking.cancelTransfer(user, property, transfer);
		assertOwned(first, owned.getFirst(), "70000");
		assertOwned(second, owned.getFirst(), "20000");
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		assertThat(count("bank_transfer_allocations")).isEqualTo(2);
		// 취소 후 더 최근에 다른 은행 금액을 입력해도 양쪽 현재 장부는 취소된 상태를 유지합니다.
		balanceChecks.create(user, property, new BankBalanceCheckRequests.Create(UUID.randomUUID(), first,
		    "999999", OffsetDateTime.now(clock), "BANK_APP", null));
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		// 취소 후 편집에서 자동 선택한 두 표시 행을 함께 요청합니다.
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(source, transfer)));
		assertThat(banking.workspace(user, property).rows()).isEmpty();
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		UUID importedAgain = transferFile(first, "EXPENSE", "10000", "90000");
		banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(UUID.randomUUID(), importedAgain, second, parts));
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		assertThat(count("bank_transfer_postings")).isEqualTo(2);
	}

	/** 입금 쪽에서 설정해도 상대 출금 통장의 한도를 잠금 안에서 검증하고 실패한 이체는 전부 롤백합니다. */
	@Test
	void transferRequiresKnownOutgoingFundsAndRejectsPerBuildingOverdraftWithBalancedTotal() {
		List<UUID> owned = manualIncomeBuildings();
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "출금 통장").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "10000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
			new BankingBalanceRequests.OpeningPart(owned.getFirst(), "50000"),
			new BankingBalanceRequests.OpeningPart(owned.getLast(), "50000")), first));
		UUID source = transferFile(first, "INCOME", "10000", "110000");
		UUID transfer = UUID.randomUUID();
		List<BankingRequests.TransferAllocation> excessive = List.of(
			new BankingRequests.TransferAllocation(owned.getFirst(), "8000"),
			new BankingRequests.TransferAllocation(owned.getLast(), "2000"));
		assertThatThrownBy(() -> banking.postTransfer(user, property,
			new BankingRequests.TransferFromTransaction(transfer, source, second, excessive)))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_BALANCE_REQUIRED"));
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
			new BankingBalanceRequests.OpeningPart(owned.getFirst(), "7000"),
			new BankingBalanceRequests.OpeningPart(owned.getLast(), "3000")), second));
		assertThatThrownBy(() -> banking.postTransfer(user, property,
			new BankingRequests.TransferFromTransaction(transfer, source, second, excessive)))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_BALANCE_EXCEEDED"));
		assertThat(count("bank_transfer_postings")).isZero();
		assertThat(count("bank_transfer_allocations")).isZero();
		List<BankingRequests.TransferAllocation> exact = List.of(
			new BankingRequests.TransferAllocation(owned.getFirst(), "7000"),
			new BankingRequests.TransferAllocation(owned.getLast(), "3000"));
		var request = new BankingRequests.TransferFromTransaction(transfer, source, second, exact);
		banking.postTransfer(user, property, request);
		banking.postTransfer(user, property, request);
		assertOwned(second, owned.getFirst(), "0");
		assertOwned(second, owned.getLast(), "0");
		assertThat(count("bank_transfer_allocations")).isEqualTo(2);
		// 전기료 등 실제 비용은 보유금이 부족해도 기록하며 이체의 자금 한도를 적용하지 않습니다.
		banking.manualExpense(user, property, new BankingRequests.ManualExpense(UUID.randomUUID(), second,
			LocalDate.of(2026,10,15), "1000", "전기료", null, "AMOUNT",
			List.of(new BankingRequests.Allocation(owned.getFirst(), "102동", "1000", null))));
		assertOwned(second, owned.getFirst(), "-1000");
		UUID next = transferFile(second, "EXPENSE", "1", "-1001");
		assertThatThrownBy(() -> banking.postTransfer(user, property,
			new BankingRequests.TransferFromTransaction(UUID.randomUUID(), next, first,
				List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "1")))))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_BALANCE_EXCEEDED"));
	}


	/** 수동 이체는 원본 없이 한 번 이동하고 은행 양쪽 원본 도착·취소·묶음 삭제에서도 돈을 중복시키지 않습니다. */
	@Test
	void manualTransferPreservesMoneyExcludesProfitAndReconcilesBothBankSources() {
		List<UUID> owned = manualIncomeBuildings();
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "100000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
			new BankingBalanceRequests.OpeningPart(owned.getFirst(), "70000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "30000")), first));
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
			new BankingBalanceRequests.OpeningPart(owned.getFirst(), "20000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "80000")), second));
		List<BankingRequests.TransferAllocation> parts = List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "6000"),
			new BankingRequests.TransferAllocation(owned.getLast(), "4000"));
		UUID id = UUID.randomUUID();
		var input = new BankingRequests.ManualTransfer(id, first, second, LocalDate.of(2026,10,15), "10000", "예비비 이동", parts);
		var before = incomeStatements.get(user, property, "2026-10", "2026-10", null).records();
		var saved = banking.manualTransfer(user, property, input);
		assertThat(saved.rows()).hasSize(2).allMatch(row -> row.sourceType().equals("TRANSFER_MANUAL")
			&& row.transferId().equals(id) && row.paymentId() == null && row.expense() == null && row.balance() == null);
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		assertOwned(first, owned.getFirst(), "64000");
		assertOwned(second, owned.getFirst(), "26000");
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).records()).isEqualTo(before);
		banking.manualTransfer(user, property, input);
		assertThat(count("bank_transfer_postings")).isEqualTo(1);
		assertThatThrownBy(() -> jdbc.update("update bank_transfer_postings set manual_amount=9999 where id=?", id))
			.isInstanceOf(DataIntegrityViolationException.class);
		List<UUID> display = saved.rows().stream().map(row -> row.id()).toList();
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(display)))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_CANCEL_REQUIRED"));
		// 은행 원본 없는 두 표시 행도 취소·양쪽 선택 삭제하며 재시도로 부활하지 않습니다.
		banking.cancelTransfer(user, property, id);
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(display.getFirst()))))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_DELETE_PAIR_REQUIRED"));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(display));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(display));
		assertThat(banking.manualTransfer(user, property, input).rows()).isEmpty();
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		UUID nextId = UUID.randomUUID();
		banking.manualTransfer(user, property, new BankingRequests.ManualTransfer(nextId, first, second, input.date(), "10000", null, parts));
		var outgoing = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 10:00:00,예비비 이동,10000,0,90000");
		var outgoingPreview = banking.preview(user, property, outgoing, first).rows().getFirst();
		assertThat(outgoingPreview.transferId()).isEqualTo(nextId);
		banking.upload(user, property, outgoing, new BankingRequests.Import(List.of(new BankingRequests.Selection(outgoingPreview.id(),
			null, null, null, null, null, true, second, nextId, parts)), first));
		var incoming = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 10:00:00,예비비 이동,0,10000,110000"));
		var incomingPreview = banking.preview(user, property, incoming, second).rows().getFirst();
		assertThat(incomingPreview.transferId()).isEqualTo(nextId);
		var reconciled = banking.upload(user, property, incoming, new BankingRequests.Import(List.of(new BankingRequests.Selection(incomingPreview.id(),
			null, null, null, null, null, true, first, nextId, parts)), second));
		assertThat(reconciled.rows()).hasSize(2).allMatch(row -> row.sourceType().equals("BANK_IMPORT") && row.transferId().equals(nextId));
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		assertOwned(first, owned.getFirst(), "64000");
		assertOwned(second, owned.getFirst(), "26000");
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).records()).isEqualTo(before);
		banking.cancelTransfer(user, property, nextId);
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(reconciled.rows().stream().map(row -> row.id()).toList()));
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		assertThat(banking.workspace(user, property).rows()).isEmpty();
	}

	/** 수동 이체는 잘못된 통장·미래일·자금 초과·불완전 귀속을 전부 거부하고 이체 일부만 남기지 않습니다. */
	@Test
	void manualTransferRejectsInvalidAccountsOverdraftAndPartialAllocation() {
		List<UUID> owned = manualIncomeBuildings();
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "10000");
		seedAccountOpening(second, "100000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026,9,30), List.of(
			new BankingBalanceRequests.OpeningPart(owned.getFirst(), "3000"), new BankingBalanceRequests.OpeningPart(owned.getLast(), "7000")), first));
		for (var input : List.of(
			new BankingRequests.ManualTransfer(UUID.randomUUID(), first, first, LocalDate.of(2026,10,15), "100", null, List.of()),
			new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second, LocalDate.of(2027,1,1), "100", null, List.of()),
			new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second, LocalDate.of(2026,10,15), "10001", null, List.of()),
			new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second, LocalDate.of(2026,10,15), "10000", null,
				List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "4000"), new BankingRequests.TransferAllocation(owned.getLast(), "6000"))),
			new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second, LocalDate.of(2026,10,15), "10000", null,
				List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "3000")))))
			assertThatThrownBy(() -> banking.manualTransfer(user, property, input)).isInstanceOf(BusinessException.class);
		assertThat(count("bank_transfer_postings")).isZero();
		assertThat(count("bank_transfer_allocations")).isZero();
		assertLedger(first, "10000");
		transferFile(first, "EXPENSE", "100", "9900");
		assertThatThrownBy(() -> banking.manualTransfer(user, property, new BankingRequests.ManualTransfer(UUID.randomUUID(),
			first, second, LocalDate.of(2026,10,15), "100", null, List.of(new BankingRequests.TransferAllocation(owned.getFirst(), "100")))))
			.isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("BANK_TRANSFER_EXISTING_TRANSACTION"));
		assertThat(count("bank_transfer_postings")).isZero();
	}

	/** 동 없는 관리대상도 통장 자금 한도만 확인해 수동 이체를 등록하고 취소할 수 있습니다. */
	@Test
	void manualTransferWithoutBuildingsUsesAccountFundsAndNeverCreatesExpenseOrReceipt() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "10000");
		seedAccountOpening(second, "0");
		var request = new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second, LocalDate.of(2026,10,15), "10000", null, List.of());
		assertThat(banking.manualTransfer(user, property, request).rows()).hasSize(2);
		assertLedger(first, "0");
		assertLedger(second, "10000");
		assertThat(count("expenses")).isZero();
		assertThat(count("payments")).isZero();
		banking.cancelTransfer(user, property, request.id());
		assertLedger(first, "10000");
		assertLedger(second, "0");
	}

	/** 운영 기준 69개 Migration의 은행 이체·원본을 보존한 채 수동 이체 구조로 한 번 업그레이드합니다. */
	@Test
	void manualTransferMigrationPreservesCurrentBankPostingAndImmutableSource() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		UUID source = transferFile(first, "EXPENSE", "10000", "90000");
		UUID transfer = UUID.randomUUID();
		banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(transfer, source, second));
		String schema = "manual_transfer_" + UUID.randomUUID().toString().replace("-", "");
		Flyway previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			.schemas(schema).defaultSchema(schema).target("20261107001509").load();
		previous.migrate();
		try {
			new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
				for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts", "accounting_profiles",
					"accounting_accounts", "bank_transactions", "bank_transfer_postings", "bank_transfer_allocations"))
					copyPreviousTable(schema, table);
			});
			String before = jdbc.queryForObject("select to_jsonb(p)::text from " + schema + ".bank_transfer_postings p where id=?", String.class, transfer);
			var sources = jdbc.queryForList("select * from " + schema + ".bank_transactions order by id");
			Flyway next = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema).defaultSchema(schema).load();
			// 수동 이체 확장과 후속 미지급 저장을 적용해도 기존 이체·은행 원본을 보존해야 합니다.
			int pendingMigrations = next.info().pending().length;
				assertThat(next.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
			next.validate();
			assertThat(jdbc.queryForObject("select (to_jsonb(p)-'manual_outgoing_account_id'-'manual_date'-'manual_amount'-'manual_memo_encrypted'-'deleted_at'-'deleted_by')::text from "
				+ schema + ".bank_transfer_postings p where id=?", String.class, transfer)).isEqualTo(before);
			assertThat(jdbc.queryForList("select * from " + schema + ".bank_transactions order by id")).isEqualTo(sources);
			assertThatThrownBy(() -> jdbc.update("update " + schema + ".bank_transfer_postings set counterpart_account_id=? where id=?", first, transfer))
				.isInstanceOf(DataIntegrityViolationException.class);
			jdbc.update("update " + schema + ".bank_transfer_postings set canceled_at=now(),canceled_by=? where id=?", user, transfer);
			assertThat(jdbc.queryForObject("select source_transaction_id from " + schema + ".bank_transfer_postings where id=?", UUID.class, transfer)).isEqualTo(source);
		} finally {
			jdbc.execute("drop schema " + schema + " cascade");
		}
	}

	/** 같은 출금 통장의 자금을 동시에 옮겨도 관리대상 잠금 뒤 최신 잔고를 읽어 한 번만 허용합니다. */
	@Test
	void concurrentManualTransfersCannotSpendTheSameAccountFunds() throws Exception {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "10000");
		seedAccountOpening(second, "0");
		CountDownLatch gate = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<Boolean>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++) results.add(pool.submit(() -> {
				gate.await();
				try {
					banking.manualTransfer(user, property, new BankingRequests.ManualTransfer(UUID.randomUUID(), first, second,
						LocalDate.of(2026,10,15), "6000", null, List.of()));
					return true;
				} catch (BusinessException error) {
					assertThat(error.code()).isEqualTo("BANK_TRANSFER_BALANCE_EXCEEDED");
					return false;
				}
			}));
			gate.countDown();
			int success = 0;
			for (Future<Boolean> result : results) if (result.get(10, TimeUnit.SECONDS)) success++;
			assertThat(success).isEqualTo(1);
		}
		assertLedger(first, "4000");
		assertLedger(second, "6000");
		assertThat(count("bank_transfer_postings")).isEqualTo(1);
	}

	private void assertOwned(UUID account, UUID building, String expected) {
		assertThat(cashBalances.workspace(user, property, "2026-10", account).buildings().stream()
		    .filter(row -> row.id().equals(building)).findFirst().orElseThrow().balance()).isEqualTo(expected);
	}

	/** 업로드 세대 검색은 현재 소속 대표·가족 이름을 같은 세대에만 전달합니다. */
	@Test
	void bankingHouseholdSearchIncludesItsRepresentativeAndFamilyNames() {
		var options = banking.workspace(user, property).units();
		assertThat(options.stream().filter(value -> value.id().equals(unit)).findFirst().orElseThrow().residentNames())
		    .containsExactlyInAnyOrder("김대표", "김가족").doesNotContain("이대표");
		assertThat(options.stream().filter(value -> value.id().equals(otherUnit)).findFirst().orElseThrow().residentNames())
		    .containsExactly("이대표");
	}

	/** 한쪽 원본만으로 양쪽 장부를 반영하고 상대 원본 수신·취소·재시도에서 중복 이동을 막습니다. */
	@Test
	void singleSourceTransferReconcilesCounterpartAndCancelsBothLedgerEffects() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "100000");
		var incomingFile = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,김대표,0,10000,110000");
		var incoming = banking.preview(user, property, incomingFile, first).rows().getFirst();
		var selection = new BankingRequests.Import(List.of(new BankingRequests.Selection(incoming.id(), null, null,
		    null, null, null, true, second, null)), first);
		var saved = banking.upload(user, property, incomingFile, selection);
		assertThat(saved.rows()).hasSize(2).allMatch(row -> row.automaticTransfer() && row.status().equals("TRANSFER"));
		var source = saved.rows().stream().filter(row -> first.equals(row.accountId())).findFirst().orElseThrow();
		assertThat(saved.rows()).anyMatch(row -> row.sourceType().equals("TRANSFER_AUTO") && row.accountId().equals(second)
		    && row.direction().equals("EXPENSE") && row.balance() == null && row.transferAccountId().equals(first));
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
		assertThat(jdbc.queryForObject("select report_group from accounting_accounts where property_id=? and code='103'", String.class, property)).isEqualTo("ASSET");
		assertLedger(first, "110000");
		assertLedger(second, "90000");
		banking.upload(user, property, incomingFile, selection);
		assertThat(count("bank_transfer_postings")).isEqualTo(1);

		var outgoingFile = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:01:00,하나로 이체,10000,0,90000"));
		var outgoing = banking.preview(user, property, outgoingFile, second).rows().getFirst();
		assertThat(outgoing.transferId()).isEqualTo(source.transferId());
		assertThat(outgoing.transferAccountId()).isEqualTo(first);
		assertThatThrownBy(() -> banking.upload(user, property, outgoingFile,
		    new BankingRequests.Import(List.of(new BankingRequests.Selection(outgoing.id(), null, null, null, null)), second)))
		    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_CONFIRM_REQUIRED"));
		var matched = banking.upload(user, property, outgoingFile, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(outgoing.id(), null, null, null, null, null, true, first, source.transferId())), second));
		assertThat(matched.rows()).hasSize(2).noneMatch(row -> row.sourceType().equals("TRANSFER_AUTO"));
		UUID outgoingId = matched.rows().stream().filter(row -> row.direction().equals("EXPENSE")).findFirst().orElseThrow().id();
		assertThatThrownBy(() -> jdbc.update("insert into bank_transfers(id,property_id,outgoing_id,incoming_id,created_by,created_at) values (?,?,?,?,?,now())",
		    UUID.randomUUID(), property, outgoingId, source.id(), user)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("update bank_transfer_postings set counterpart_account_id=? where id=?", first, source.transferId()))
		    .isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("delete from bank_transfer_postings where id=?", source.transferId()))
		    .isInstanceOf(DataIntegrityViolationException.class);
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertLedger(first, "110000");
		assertLedger(second, "90000");
		var canceled = banking.cancelTransfer(user, property, source.transferId());
		banking.cancelTransfer(user, property, source.transferId());
		assertThat(canceled.rows()).allMatch(row -> row.status().equals("CANCELED"));
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		assertThat(cashBalances.workspace(user, property, "2026-10").bankBalance()).isEqualTo("200000");
		assertThat(cashBalances.workspace(user, property, "2026-10").pending()).isEmpty();
		banking.upload(user, property, incomingFile, selection);
		assertLedger(first, "100000");
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
	}

	/** 출금 원본에서 시작해도 반대편 입금을 만들며 원본 도착 전 취소하면 양쪽 장부를 되돌립니다. */
	@Test
	void outgoingSourceTransferCanBeCanceledBeforeCounterpartUpload() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		seedAccountOpening(first, "100000");
		seedAccountOpening(second, "100000");
		UUID original = transferFile(first, "EXPENSE", "10000", "90000");
		UUID request = UUID.randomUUID();
		var saved = banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(request, original, second));
		assertThat(saved.rows()).anyMatch(row -> row.sourceType().equals("TRANSFER_AUTO") && row.direction().equals("INCOME"));
		assertLedger(first, "90000");
		assertLedger(second, "110000");
		banking.postTransfer(user, property, new BankingRequests.TransferFromTransaction(request, original, second));
		banking.cancelTransfer(user, property, request);
		assertLedger(first, "100000");
		assertLedger(second, "100000");
		assertThat(jdbc.queryForObject("select balance from bank_transactions where id=?", BigDecimal.class, original))
		    .isEqualByComparingTo("90000");
		var counterpartFile = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:01:00,내부 이동,0,10000,110000"));
		var counterpart = banking.preview(user, property, counterpartFile, second).rows().getFirst();
		assertThat(counterpart.status()).isEqualTo("CANCELED");
		var reconciled = banking.upload(user, property, counterpartFile, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(counterpart.id(), null, null, null, null, null, true, first, request)), second));
		assertThat(reconciled.rows()).hasSize(2).allMatch(row -> row.status().equals("CANCELED"))
		    .noneMatch(row -> row.sourceType().equals("TRANSFER_AUTO"));
		assertLedger(first, "100000");
		assertLedger(second, "100000");
	}

	/** 같은 통장·없는 통장과 이미 비용으로 확정한 상대 원본은 자동 이체로 변경하지 않습니다. */
	@Test
	void singleSourceTransferRejectsInvalidTargetAndClassifiedCounterpartAtomically() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		UUID original = transferFile(first, "INCOME", "10000", "110000");
		for (UUID invalid : List.of(first, UUID.randomUUID()))
			assertThatThrownBy(() -> banking.postTransfer(user, property,
			    new BankingRequests.TransferFromTransaction(UUID.randomUUID(), original, invalid)))
			    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("INVALID_TRANSFER_ACCOUNT"));
		var file = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,청소,10000,0,90000"));
		var preview = banking.preview(user, property, file, second).rows().getFirst();
		banking.upload(user, property, file, new BankingRequests.Import(List.of(new BankingRequests.Selection(
		    preview.id(), null, null, null, new BankingRequests.Expense("청소", null, "PROPERTY", false, List.of()))), second));
		assertThatThrownBy(() -> banking.postTransfer(user, property,
		    new BankingRequests.TransferFromTransaction(UUID.randomUUID(), original, second)))
		    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_CONFLICT"));
		assertThat(count("bank_transfer_postings")).isZero();
		assertThat(count("expenses")).isEqualTo(1);
	}

	/** 같은 날·금액의 여러 이체가 있으면 입금자명 추정으로 하나를 고르지 않고 검토를 요구합니다. */
	@Test
	void singleSourceTransferRejectsAmbiguousCounterpartAndPreservesBothPostings() {
		UUID first = bankAccountSettings.read(user, property).accountId();
		UUID second = addAccount("090", "카카오뱅크", "000123456789", "예비비").accountId();
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,첫 이체,10000,0,90000\n2026-10-15 09:05:00,둘째 이체,10000,0,80000");
		var preview = banking.preview(user, property, file, first);
		banking.upload(user, property, file, new BankingRequests.Import(preview.rows().stream().map(row ->
		    new BankingRequests.Selection(row.id(), null, null, null, null, null, true, second, null)).toList(), first));
		var counterpart = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:01:00,내부 이동,0,10000,110000"));
		assertThatThrownBy(() -> banking.preview(user, property, counterpart, second))
		    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_MATCH_AMBIGUOUS"));
		assertThat(count("bank_transfer_postings")).isEqualTo(2);
		assertThat(count("bank_transactions")).isEqualTo(2);
	}

	private void assertLedger(UUID account, String expected) {
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().stream()
		    .filter(row -> row.id().equals(account)).findFirst().orElseThrow().calculatedBalance())
		    .isEqualTo(expected);
	}

	/** 이체는 명단 이름과 같아도 자동 수납하지 않으며 원본·연결·취소·재연결 이력만 보존합니다. */
	@Test
	void internalTransfersPreserveRawBalancesWithoutCreatingPaymentsOrExpenses() {
		var first = bankAccountSettings.read(user, property);
		var second = addAccount("090", "카카오뱅크", "000123456789", "옮긴 통장");
		var outgoing = transferFile(first.accountId(), "EXPENSE", "10000", "90000");
		var incoming = transferFile(second.accountId(), "INCOME", "10000", "110000");
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
		var before = cashBalances.workspace(user, property, "2026-10");
		var request = new BankingRequests.Transfer(UUID.randomUUID(), outgoing,
		    incoming);
		var linked = banking.connectTransfer(user, property, request);
		assertThat(linked.rows()).hasSize(2)
		    .allMatch(r -> r.status().equals("TRANSFER") && r.transferId().equals(request.id()));
		banking.connectTransfer(user, property, request);
		assertThat(count("bank_transfers")).isEqualTo(1);
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.bankBalance()).isEqualTo("200000").isEqualTo(before.bankBalance());
		assertThat(after.buildings()).isEqualTo(before.buildings());
		assertThat(after.pending()).isEmpty();
		assertThatThrownBy(() -> banking.confirmExpense(user, property, outgoing,
		    new BankingRequests.Expense("이체", null, "AMOUNT", false,
		        List.of(new BankingRequests.Allocation(null, "외부", "10000", null)))))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("BANK_TRANSFER_CONFLICT"));
		assertThatThrownBy(() -> jdbc.update("update bank_transactions set amount=9999 where id=?", outgoing))
		    .isInstanceOf(DataAccessException.class);
		banking.cancelTransfer(user, property, request.id());
		banking.cancelTransfer(user, property, request.id());
		assertThat(banking.workspace(user, property).rows()).allMatch(r -> r.status().equals("TRANSFER_PENDING"));
		assertThat(cashBalances.workspace(user, property, "2026-10").pending()).hasSize(2);
		var relink = new BankingRequests.Transfer(UUID.randomUUID(), outgoing, incoming);
		banking.connectTransfer(user, property, relink);
		assertThat(banking.workspace(user, property).deletionGroups()).singleElement()
			.satisfies(group -> assertThat(group.requiresCancellation()).isTrue());
		assertThatThrownBy(() -> banking.deleteMany(user, property,
			new BankingRequests.DeleteMany(List.of(outgoing, incoming))))
			.isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_CANCEL_REQUIRED"));
		banking.cancelTransfer(user, property, relink.id());
		assertThatThrownBy(() -> banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(outgoing))))
			.isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.code()).isEqualTo("BANK_TRANSFER_DELETE_PAIR_REQUIRED"));
		banking.deleteMany(user, property,
		    new BankingRequests.DeleteMany(List.of(outgoing, incoming)));
		assertThat(banking.workspace(user, property).rows()).isEmpty();
		assertThat(count("bank_transfers")).isEqualTo(2);
		assertThat(count("payments")).isZero();
		assertThat(count("expenses")).isZero();
	}

	/** 같은 통장·다른 금액의 이체 연결을 거부하고 분류 실패 시 선택 전체를 롤백합니다. */
	@Test
	void rejectsInvalidTransferSourcesAndRollsBackNonprimaryUploads() {
		var first = bankAccountSettings.read(user, property);
		var second = addAccount("090", "카카오뱅크", "000123456789", null);
		var outgoing = transferFile(first.accountId(), "EXPENSE", "10000", "90000");
		var sameAccount = transferFile(first.accountId(), "INCOME", "10000", "100000");
		var wrongAmount = transferFile(second.accountId(), "INCOME", "20000", "20000");
		for (UUID incoming : List.of(sameAccount, wrongAmount))
			assertThatThrownBy(() -> banking.connectTransfer(user, property,
			    new BankingRequests.Transfer(UUID.randomUUID(), outgoing, incoming)))
			    .isInstanceOf(BusinessException.class);
		long sources = count("bank_transactions");
		var file = kakaoFile(
		    csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 10:00:00,김대표,0,5000,25000\n2026-10-15 11:00:00,청소,10000,0,15000"));
		var preview = banking.preview(user, property, file, second.accountId());
		var invalid = new BankingRequests.Expense("청소", null, "AMOUNT", false,
		    List.of(new BankingRequests.Allocation(null, "외부", "9999", null)));
		assertThatThrownBy(() -> banking.upload(user, property, file,
		    new BankingRequests.Import(preview.rows().stream()
		        .map(r -> new BankingRequests.Selection(r.id(), null, null, null,
		            r.direction().equals("EXPENSE") ? invalid : null))
		        .toList(), second.accountId())))
		    .isInstanceOf(BusinessException.class);
		assertThat(count("bank_transactions")).isEqualTo(sources);
		assertThat(count("payments")).isZero();
	}

	private BankAccountSettings.Response addAccount(String code, String name,
	    String number, String alias) {
		var primary = bankAccountSettings.read(user, property);
		return bankAccountSettings.save(user, property, new BankAccountSettings.Save(
		    UUID.randomUUID(), null, code, name, number, "관리단", alias, false, primary.accountId()));
	}

	private UUID transferFile(UUID account, String direction, String amount, String balance) {
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,김대표,"
		    + (direction.equals("EXPENSE") ? amount + ",0" : "0," + amount) + "," + balance);
		if (bankAccountSettings.list(user, property).stream()
		    .anyMatch(a -> a.accountId().equals(account) && a.bankCode().equals("090")))
			file = kakaoFile(file);
		var preview = banking.preview(user, property, file, account);
		var saved = banking.upload(user, property, file,
		    new BankingRequests.Import(
		        preview.rows().stream().map(r -> new BankingRequests.Selection(r.id(),
		            null, null, null, null, null, true)).toList(),
		        account));
		return saved.rows().stream()
		    .filter(r -> r.accountId().equals(account) && r.direction().equals(direction) && r.amount().equals(amount))
		    .findFirst().orElseThrow().id();
	}

	/** 세대 없이 기타 입금을 확정하며 원본·관리비 충당을 만들지 않고 요청 내용까지 재시도 검증합니다. */
	@Test
	void manualOtherIncomeDoesNotRequireHouseholdAndReplaysWithoutDuplicate() {
		UUID id = UUID.randomUUID();
		var request = new PaymentRequests.Manual(id, null, LocalDate.of(2026, 10, 15), "12000", null, "OTHER", "외부 관리단",
		    "수리비", null, null);
		var result = service.manual(user, property, request);
		var saved = result.payments().getFirst();
		assertThat(saved.receiptType()).isEqualTo("OTHER");
		assertThat(saved.status()).isEqualTo("CONFIRMED");
		assertThat(saved.unitId()).isEmpty();
		assertThat(saved.payer()).isEqualTo("외부 관리단");
		assertThat(saved.incomeCategory()).isEqualTo("수리비");
		assertThat(saved.allocations()).isEmpty();
		assertThat(saved.incomeAllocation()).isNull();
		assertThat(saved.bankTransactionId()).isNull();
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payment_allocations")).isZero();
		assertThat(service.manual(user, property, request).payments()).hasSize(1);
		assertThat(cashBalances.workspace(user, property, "2026-10").incomes()).singleElement().satisfies(i -> {
			assertThat(i.id()).isEqualTo(id);
			assertThat(i.kind()).isEqualTo("OTHER");
			assertThat(i.available()).isEqualTo("12000");
		});
		assertThatThrownBy(() -> service.manual(user, property,
		    new PaymentRequests.Manual(id, null, request.date(), "12000", null, "OTHER", "다른 입금자", "수리비", null, null)))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("PAYMENT_REQUEST_CONFLICT"));
		service.cancel(user, property, id, "잘못 입력");
		assertThat(cashBalances.workspace(user, property, "2026-10").incomes()).isEmpty();
	}

	/** 수동 등록에는 자동 매칭 용도를 제공하지 않으며 각 용도의 세대·입금자·항목 모양을 서버에서도 제한합니다. */
	@Test
	void manualIncomeRejectsWrongPurposeFieldsWithoutSaving() {
		var date = LocalDate.of(2026, 10, 15);
		for (var request : List.of(
		    new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1000", null, "HOUSEHOLD", null, null, null,
		        null),
		    new PaymentRequests.Manual(UUID.randomUUID(), unit, date, "1000", null, "OTHER", "외부", "분담금", null, null),
		    new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1000", null, "OTHER", null, "분담금", null, null),
		    new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1000", null, "OTHER", "외부", null, null, null),
		    new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1000", null, "SHARED", "은행", "이자", null, null),
		    new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1000", null, "AUTO", "김대표", null, null, null)))
			assertThatThrownBy(() -> service.manual(user, property, request)).isInstanceOf(BusinessException.class);
		assertThat(count("payments")).isZero();
	}

	/** 균등·비율·직접 금액 모두 입금 전액만 귀속하며 취소 시 동별 보유금에서 제외하고 배분 이력은 보존합니다. */
	@Test
	void manualSharedIncomeSupportsAllAllocationModesAndCancel() {
		List<UUID> targets = manualIncomeBuildings();
		var baseline = cashBalances.workspace(user, property, "2026-10").bankBalance();
		for (String mode : List.of("EQUAL", "RATIO", "AMOUNT")) {
			var split = manualIncomeSplit(targets, mode, "250", "750");
			UUID id = UUID.randomUUID();
			var request = new PaymentRequests.Manual(id, null, LocalDate.of(2026, 10, 15), "1000", null, "SHARED", "은행",
			    "예금이자", null, split);
			var saved = service.manual(user, property, request).payments().stream().filter(r -> r.id().equals(id))
			    .findFirst().orElseThrow();
			assertThat(saved.incomeAllocation().allocations()).extracting(a -> a.amount())
			    .containsExactly("EQUAL".equals(mode) ? "500" : "250", "EQUAL".equals(mode) ? "500" : "750");
			service.manual(user, property, request);
			assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(b -> b.income())
			    .containsExactlyInAnyOrder("EQUAL".equals(mode) ? "500" : "250", "EQUAL".equals(mode) ? "500" : "750");
			assertThat(cashBalances.workspace(user, property, "2026-10").bankBalance()).isEqualTo(baseline);
			service.cancel(user, property, id, "배분 정정");
			assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(b -> b.income())
			    .containsOnly("0");
		}
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("income_allocations")).isEqualTo(6);
		assertThat(count("payment_allocations")).isZero();
	}

	@Test
	void manualSharedIncomeRejectsFractionMismatchAndForeignBuildingAtomically() {
		List<UUID> targets = manualIncomeBuildings();
		var date = LocalDate.of(2026, 10, 15);
		for (var split : List.of(manualIncomeSplit(targets, "EQUAL", "0", "0"),
		    manualIncomeSplit(targets, "AMOUNT", "250", "750"),
		    manualIncomeSplit(List.of(targets.getFirst(), UUID.randomUUID()), "AMOUNT", "500", "501"))) {
			var request = new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1001", null, "SHARED", "은행",
			    "예금이자", null, split);
			assertThatThrownBy(() -> service.manual(user, property, request)).isInstanceOf(BusinessException.class);
		}
		assertThat(count("payments")).isZero();
		assertThat(count("income_allocations")).isZero();
		var input = manualIncomeSplit(targets, "AMOUNT", "500", "501");
		var request = new PaymentRequests.Manual(UUID.randomUUID(), null, date, "1001", null, "SHARED", "은행", "예금이자",
		    null, input);
		service.manual(user, property, request);
		var changed = new PaymentRequests.Manual(request.id(), null, date, "1001", null, "SHARED", "은행", "예금이자", null,
		    manualIncomeSplit(targets, "AMOUNT", "501", "500"));
		assertThatThrownBy(() -> service.manual(user, property, changed)).isInstanceOf(BusinessException.class);
		assertThat(count("payments")).isEqualTo(1);
		assertThat(count("income_allocations")).isEqualTo(2);
	}

	/** 같은 은행 거래를 나중에 업로드하면 기존 수동 기타 입금으로 연결해 동별 입금을 중복 집계하지 않습니다. */
	@Test
	void laterBankImportLinksManualSharedIncomeWithoutDoubleCounting() {
		List<UUID> targets = manualIncomeBuildings();
		UUID id = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(id, null, LocalDate.of(2026, 10, 15), "1000", null,
		    "SHARED", "은행", "예금이자", null, manualIncomeSplit(targets, "EQUAL", "0", "0")));
		var file = bank("은행", "1000");
		var preview = banking.preview(user, property, file);
		var imported = banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, null, null, null))));
		var bankReceipt = imported.rows().getFirst().paymentId();
		service.link(user, property, bankReceipt, id);
		var cash = cashBalances.workspace(user, property, "2026-10");
		assertThat(cash.buildings()).extracting(b -> b.income()).containsOnly("500");
		assertThat(cash.entries()).hasSize(2);
		assertThat(service.workspace(user, property).payments()).filteredOn(p -> p.id().equals(id)).singleElement()
		    .satisfies(p -> assertThat(p.bankTransactionId()).isNotNull());
		assertThat(count("income_allocations")).isEqualTo(2);
	}

	@Test
	void manualOtherIncomeCanRecoverExternalShareAndCannotUseSharedIncome() {
		List<UUID> targets = manualIncomeBuildings();
		UUID receipt = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(receipt, null, LocalDate.of(2026, 10, 15), "1000",
		    null, "OTHER", "외부 관리단", "분담금", null, null));
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,공동 수리,1000,0,10000");
		var preview = banking.preview(user, property, file);
		var expense = new BankingRequests.Expense("공동 수리", null, "AMOUNT", false,
		    List.of(new BankingRequests.Allocation(null, "외부 관리단", "1000", null)));
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, null, null, expense))));
		var external = cashBalances.workspace(user, property, "2026-10").externals().getFirst();
		cashBalances.settle(user, property, new BankingBalanceRequests.Settlement(
		    UUID.randomUUID(), external.id(), receipt, "500"));
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().received())
		    .isEqualTo("500");
		UUID shared = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(shared, null, LocalDate.of(2026, 10, 15), "1000",
		    null, "SHARED", "은행", "예금이자", null, manualIncomeSplit(targets, "EQUAL", "0", "0")));
		assertThatThrownBy(() -> cashBalances.settle(user, property,
		    new BankingBalanceRequests.Settlement(UUID.randomUUID(), external.id(),
		        shared, "500")))
		    .isInstanceOf(BusinessException.class);
		service.cancel(user, property, receipt, "오입금");
		assertThat(cashBalances.workspace(user, property, "2026-10").externals().getFirst().received()).isEqualTo("0");
	}

	/** 동이 직접 납부한 돈은 세대 없이 한 동 전액 또는 2동 100만원·3동 50만원으로 수동·업로드 모두 지정합니다. */
	@Test
	void buildingDepositsSupportSingleTargetAndUnequalAmountsForManualAndUpload() {
		List<UUID> targets = manualIncomeBuildings();
		jdbc.update("update buildings set name='2동' where id=?", targets.getFirst());
		jdbc.update("update buildings set name='3동' where id=?", targets.getLast());
		var single = new BankingRequests.Expense("동별 입금", null, "AMOUNT", false, List.of(
		    new BankingRequests.Allocation(targets.getFirst(), null, "1000000", null)));
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "1000000", null, "SHARED", "2동", "동별 입금", null, single));
		var split = new BankingRequests.Expense("동별 입금", null, "AMOUNT", false, List.of(
		    new BankingRequests.Allocation(targets.getFirst(), null, "1000000", null),
		    new BankingRequests.Allocation(targets.getLast(), null, "500000", null)));
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "1500000", null, "SHARED", "동별 분담금", "동별 입금", null, split));
		var file = bank("추가 동별 분담금", "1500000");
		var preview = banking.preview(user, property, file);
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, "동별 입금", null, null, split))));
		var cash = cashBalances.workspace(user, property, "2026-10");
		assertThat(cash.buildings()).filteredOn(b -> b.id().equals(targets.getFirst())).singleElement()
		    .satisfies(b -> assertThat(b.income()).isEqualTo("3000000"));
		assertThat(cash.buildings()).filteredOn(b -> b.id().equals(targets.getLast())).singleElement()
		    .satisfies(b -> assertThat(b.income()).isEqualTo("1000000"));
		assertThat(service.workspace(user, property).payments()).allSatisfy(p -> {
			assertThat(p.receiptType()).isEqualTo("OTHER");
			assertThat(p.unitId()).isEmpty();
			assertThat(p.allocations()).isEmpty();
		});
		assertThat(count("bank_transactions")).isEqualTo(1);
		assertThat(count("payments")).isEqualTo(3);
		assertThat(count("income_allocations")).isEqualTo(5);
	}

	/** 조회 회귀 테스트의 통장 초기 잔액을 동별 귀속과 독립적으로 준비합니다. */
	private void seedAccountOpening(UUID account, String amount) {
		jdbc.update("insert into bank_opening_balances(id,property_id,bank_account_id,cutoff_date,amount,revision,"
		    + "recorded_by,recorded_at) values (?,?,?,date '2026-09-30',?,1,?,now())",
		    UUID.randomUUID(), property, account, new BigDecimal(amount), user);
	}

	/** 혼합 입금의 외부 몫·비율 잔액·기존 정산 연결을 실제 PostgreSQL에서 함께 검증합니다. */
	@Test
	void mixedIncomeKeepsExternalMoneyOutOfBuildingFundsAndReusesSettlement() {
		List<UUID> targets = manualIncomeBuildings();
		jdbc.update("update properties set has_buildings=true where id=?", property);
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 08:00:00,KT04,0,709926,709926");
		var preview = banking.preview(user, property, file);
		var split = new BankingRequests.Expense("KT04", null, "RATIO", false, List.of(
		    new BankingRequests.Allocation(targets.getFirst(), null, "177482", "25"),
		    new BankingRequests.Allocation(targets.getLast(), null, "177481", "25"),
		    new BankingRequests.Allocation(null, "101동", "354963", "50")));
		var saved = banking.upload(user, property, file, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(preview.rows().getFirst().id(), null, "KT04", null, null, split))));
		var incoming = saved.rows().getFirst();
		var cash = cashBalances.workspace(user, property, "2026-10");
		assertThat(cash.buildings()).extracting(b -> b.income()).containsExactlyInAnyOrder("177482", "177481");
		assertThat(cash.entries()).hasSize(2);
		var fund = cash.incomes().stream().filter(i -> "EXTERNAL".equals(i.kind())).findFirst().orElseThrow();
		assertThat(fund.amount()).isEqualTo("354963");
		assertThat(fund.available()).isEqualTo("354963");
		assertThat(fund.paymentId()).isEqualTo(incoming.paymentId());
		assertThat(cash.accounts()).singleElement().satisfies(a -> assertThat(a.calculatedBalance()).isEqualTo("709926"));
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).otherIncomes())
		    .singleElement().satisfies(i -> assertThat(i.amount()).isEqualTo("354963"));
		var outgoingFile = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,외부 KT 지출,354963,0,354963");
		var outgoingPreview = banking.preview(user, property, outgoingFile);
		var expense = new BankingRequests.Expense("외부 KT 지출", null, "EQUAL", false,
		    List.of(new BankingRequests.Allocation(null, "101동", "354963", null)));
		var outgoingSaved = banking.upload(user, property, outgoingFile, new BankingRequests.Import(List.of(
		    new BankingRequests.Selection(outgoingPreview.rows().getFirst().id(), null, null, null, expense))));
		var external = cashBalances.workspace(user, property, "2026-10").externals().getFirst();
		assertThatThrownBy(() -> cashBalances.settle(user, property, new BankingBalanceRequests.Settlement(
		    UUID.randomUUID(), external.id(), incoming.paymentId(), "354964", fund.id())))
		    .isInstanceOf(BusinessException.class);
		UUID internal = jdbc.queryForObject("select id from income_allocations where payment_id=? and building_id=?", UUID.class,
		    incoming.paymentId(), targets.getFirst());
		assertThatThrownBy(() -> cashBalances.settle(user, property, new BankingBalanceRequests.Settlement(
		    UUID.randomUUID(), external.id(), incoming.paymentId(), "1", internal))).isInstanceOf(BusinessException.class);
		// API를 우회해도 내부 동 몫은 외부 사용으로 커밋할 수 없습니다.
		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status ->
		    jdbc.update("insert into external_settlement_links(id,property_id,allocation_id,payment_id,income_allocation_id,amount,created_by,created_at) values (?,?,?,?,?,1,?,now())",
		        UUID.randomUUID(), property, external.id(), incoming.paymentId(), internal, user)))
		    .hasStackTraceContaining("external income share required");
		var request = new BankingBalanceRequests.Settlement(UUID.randomUUID(), external.id(), incoming.paymentId(), "354963", fund.id());
		cashBalances.settle(user, property, request);
		cashBalances.settle(user, property, request);
		// 정산 후 같은 입금 배분 재시도도 새 배분·회수를 만들지 않습니다.
		banking.confirmIncomeAllocation(user, property, incoming.id(), split);
		var settled = cashBalances.workspace(user, property, "2026-10");
		assertThat(settled.incomes()).filteredOn(i -> "EXTERNAL".equals(i.kind())).singleElement()
		    .satisfies(i -> assertThat(i.available()).isEqualTo("0"));
		assertThat(settled.externals().getFirst().remaining()).isEqualTo("0");
		assertThat(settled.buildings()).extracting(b -> b.income()).containsExactlyInAnyOrder("177482", "177481");
		assertThat(incomeStatements.get(user, property, "2026-10", "2026-10", null).otherIncomes())
		    .singleElement().satisfies(i -> assertThat(i.amount()).isEqualTo("354963"));
		banking.deleteMany(user, property, new BankingRequests.DeleteMany(List.of(outgoingSaved.rows().getFirst().id())));
		assertThat(cashBalances.workspace(user, property, "2026-10").incomes()).filteredOn(i -> "EXTERNAL".equals(i.kind()))
		    .singleElement().satisfies(i -> assertThat(i.available()).isEqualTo("354963"));
		clock.set(Instant.parse("2026-11-15T00:00:00Z"));
		assertThat(cashBalances.workspace(user, property, "2026-11").incomes()).filteredOn(i -> "EXTERNAL".equals(i.kind()))
		    .singleElement().satisfies(i -> assertThat(i.available()).isEqualTo("354963"));
	}

	private List<UUID> manualIncomeBuildings() {
		List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
		for (int i = 0; i < ids.size(); i++)
			jdbc.update(
			    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,?,'ACTIVE',now(),now())",
			    ids.get(i), property, (102 + i) + "동", i);
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30), ids.stream()
		        .map(id -> new BankingBalanceRequests.OpeningPart(id, "0")).toList()));
		return ids;
	}

	private BankingRequests.Expense manualIncomeSplit(List<UUID> targets, String mode,
	    String first, String second) {
		return new BankingRequests.Expense("예금이자", null, mode, false,
		    List.of(
		        new BankingRequests.Allocation(targets.getFirst(), null, first, "25"),
		        new BankingRequests.Allocation(targets.getLast(), null, second, "75")));
	}

	/** 저장 전에 확인한 청구 계획을 그대로 전송해 날짜 정정과 부과를 하나로 확정합니다. */
	private BankingBalanceRequests.AccountOpening confirmBankOpening(BankingBalanceRequests.AccountOpening input) {
		var impact = bankBilling.preview(user, property, input.accountId(), input.cutoffDate());
		return new BankingBalanceRequests.AccountOpening(input.id(), input.accountId(), input.cutoffDate(),
		    input.amount(), input.revision(), input.reason(), impact.token(), true, input.buildings());
	}

	@Test
	void primaryBankCutoffRequiresBillingConsentAndKeepsOriginalDeadline() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 10, 14), "2026-11"));
		UUID account = bankAccountSettings.read(user, property).accountId();
		var input = new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		    LocalDate.of(2026, 10, 1), "2100000", 0L, "기본 통장 시작일 정정");
		var plan = bankBilling.preview(user, property, account, input.cutoffDate());
		assertThat(plan.previousMonth()).isEqualTo("2026-11");
		assertThat(plan.nextMonth()).isEqualTo("2026-10");
		assertThat(plan.missingMonths()).extracting(m -> m.month()).containsExactly("2026-10");
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, input))
		    .hasMessage("INITIAL_BILLING_CONFIRMATION_REQUIRED");
		assertThat(count("initial_balance_changes")).isZero();
		var confirmed = confirmBankOpening(input);
		cashBalances.saveAccountOpening(user, property, confirmed);
		cashBalances.saveAccountOpening(user, property, confirmed);
		var after = opening.workspace(user, property);
		assertThat(after.firstBillingMonth()).isEqualTo("2026-10");
		assertThat(after.cutoffDate()).isEqualTo(input.cutoffDate());
		assertThat(after.correctionDeadline()).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(jdbc.queryForObject("select count(*) from billing_periods where property_id=?", Long.class, property)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from charges where property_id=? and charge_type='MONTHLY'", Long.class, property)).isEqualTo(4);
		assertThat(after.corrections()).hasSize(1);
		assertThat(after.corrections().getFirst().details()).anyMatch(d -> "2026-10".equals(d.newBillingMonth()));
		clock.set(Instant.parse("2026-11-30T15:00:00Z"));
		cashBalances.saveAccountOpening(user, property, confirmed);
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account, input.cutoffDate(), "2200000", 1L)))
		    .hasMessage("INITIAL_BALANCE_LOCKED");
	}

	@Test
	void rejectsMovingBillingStartAfterOpeningCreditHasAlreadyBeenApplied() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 9, 30), "2026-10"));
		UUID account = bankAccountSettings.read(user, property).accountId();
		var plan = bankBilling.preview(user, property, account, LocalDate.of(2026, 9, 1));
		assertThat(plan.blockedReason()).isEqualTo("INITIAL_BILLING_HAS_APPLICATIONS");
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 9, 1), "2000000", 0L, "부과 시점 정정", plan.token(), true, null)))
		    .hasMessage("INITIAL_BILLING_HAS_APPLICATIONS");
		assertThat(opening.workspace(user, property).firstBillingMonth()).isEqualTo("2026-10");
		assertThat(count("initial_balance_changes")).isZero();
	}

	@Test
	void bankDateCorrectionRequiresAllBuildingBalancesAndRollsBackUnconfirmedChanges() {
		newHandoverTarget();
		confirmHandover(draftHandover(LocalDate.of(2026, 10, 14), "2026-11"));
		UUID account = bankAccountSettings.read(user, property).accountId();
		UUID building = UUID.randomUUID();
		jdbc.update("insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now())", building, property, "102동");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(LocalDate.of(2026, 10, 14),
		    List.of(new BankingBalanceRequests.OpeningPart(building, "2000000")), account));
		var input = confirmBankOpening(new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		    LocalDate.of(2026, 10, 1), "2100000", 0L, "통장과 동별 기준 정정"));
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, input))
		    .hasMessage("INITIAL_BUILDING_CONFIRMATION_REQUIRED");
		assertThat(opening.workspace(user, property).firstBillingMonth()).isEqualTo("2026-11");
		assertThat(count("initial_balance_changes")).isZero();
		var confirmed = new BankingBalanceRequests.AccountOpening(input.id(), account, input.cutoffDate(), input.amount(),
		    0L, input.reason(), input.billingToken(), true,
		    List.of(new BankingBalanceRequests.OpeningCorrectionPart(building, "2100000", 0L)));
		cashBalances.saveAccountOpening(user, property, confirmed);
		assertThat(cashBalances.workspace(user, property, "2026-10", account).cutoffDate()).isEqualTo(input.cutoffDate());
		assertThatThrownBy(() -> cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(), LocalDate.of(2026, 9, 30),
		        List.of(new BankingBalanceRequests.OpeningCorrectionPart(building, "1", 1L)), account, "날짜 분리 시도")))
		    .hasMessage("CASH_OPENING_BANK_DATE_MISMATCH");
	}

	/** 날짜가 같아도 통장·동별 기준 금액을 함께 검증하고 응답 유실 재시도는 중복 반영하지 않습니다. */
	@Test
	void amountOnlyBankCorrectionRequiresBuildingConfirmationAndUpdatesBothBalancesOnce() {
		newHandoverTarget();
		LocalDate cutoff = LocalDate.of(2026, 10, 14);
		confirmHandover(draftHandover(cutoff, "2026-11"));
		UUID account = bankAccountSettings.read(user, property).accountId();
		cashBalances.saveAccountOpening(user, property, new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		    account, cutoff, "1522910", 0L, "통장 시작 금액 확인"));
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		jdbc.update("insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,0,'ACTIVE',now(),now()),(?,?,?,1,'ACTIVE',now(),now())",
		    first, property, "102동", second, property, "103동");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(cutoff,
		    List.of(new BankingBalanceRequests.OpeningPart(first, "511455"),
		        new BankingBalanceRequests.OpeningPart(second, "1011455")), account));
		var incomplete = new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account, cutoff,
		    "1523016", 1L, "이자 106원 기준 정정");
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, incomplete))
		    .hasMessage("INITIAL_BUILDING_CONFIRMATION_REQUIRED");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts()).singleElement()
		    .satisfies(row -> assertThat(row.openingBalance()).isEqualTo("1522910"));
		var stale = new BankingBalanceRequests.AccountOpening(incomplete.id(), account, cutoff,
		    incomplete.amount(), 1L, incomplete.reason(), null, false,
		    List.of(new BankingBalanceRequests.OpeningCorrectionPart(first, "511508", 0L),
		        new BankingBalanceRequests.OpeningCorrectionPart(second, "1011508", 1L)));
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, stale))
		    .hasMessage("CASH_OPENING_CONFLICT");
		assertThat(jdbc.queryForObject("select amount from building_cash_openings where building_id=?", BigDecimal.class, first))
		    .isEqualByComparingTo("511455");
		var exceeded = new BankingBalanceRequests.AccountOpening(incomplete.id(), account, cutoff,
		    incomplete.amount(), 1L, incomplete.reason(), null, false,
		    List.of(new BankingBalanceRequests.OpeningCorrectionPart(first, "511455", 0L),
		        new BankingBalanceRequests.OpeningCorrectionPart(second, "101141000", 0L)));
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, exceeded))
		    .hasMessage("INITIAL_BUILDING_TOTAL_EXCEEDED");
		assertThat(jdbc.queryForObject("select amount from building_cash_openings where building_id=?", BigDecimal.class, second))
		    .isEqualByComparingTo("1011455");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts()).singleElement()
		    .satisfies(row -> assertThat(row.openingBalance()).isEqualTo("1522910"));
		var confirmed = new BankingBalanceRequests.AccountOpening(incomplete.id(), account, cutoff,
		    incomplete.amount(), 1L, incomplete.reason(), null, false,
		    List.of(new BankingBalanceRequests.OpeningCorrectionPart(first, "511508", 0L),
		        new BankingBalanceRequests.OpeningCorrectionPart(second, "1011508", 0L)));
		cashBalances.saveAccountOpening(user, property, confirmed);
		cashBalances.saveAccountOpening(user, property, confirmed);
		var after = cashBalances.workspace(user, property, "2026-11", account);
		assertThat(after.accounts()).singleElement().satisfies(row -> {
			assertThat(row.openingBalance()).isEqualTo("1523016");
			assertThat(row.calculatedBalance()).isEqualTo("1523016");
		});
		assertThat(after.buildings()).filteredOn(row -> row.id().equals(first)).singleElement().satisfies(row -> {
			assertThat(row.startBalance()).isEqualTo("511508");
			assertThat(row.balance()).isEqualTo("511508");
			assertThat(row.openingRevision()).isEqualTo(1);
		});
		assertThat(after.buildings()).filteredOn(row -> row.id().equals(second)).singleElement().satisfies(row -> {
			assertThat(row.startBalance()).isEqualTo("1011508");
			assertThat(row.balance()).isEqualTo("1011508");
			assertThat(row.openingRevision()).isEqualTo(1);
		});
		assertThat(opening.workspace(user, property).corrections()).filteredOn(row -> row.id().equals(confirmed.id()))
		    .singleElement().satisfies(row -> {
			assertThat(row.details()).hasSize(3);
			assertThat(row.bankAccountId()).isEqualTo(account);
		});
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, stale))
		    .hasMessage("BANK_OPENING_CONFLICT");
	}

	/** 추가 통장도 각각 다른 날짜의 실제 잔액을 등록하고 동별 현금·입금·인계는 만들지 않습니다. */
	@Test
	void accountOpeningsUseIndependentDatesAndDoNotCreateBuildingCashOrReceipts() {
		var first = bankAccountSettings.read(user, property);
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비");
		var before = cashBalances.workspace(user, property, "2026-10");
		long batches = count("opening_balance_batches");
		var a = confirmBankOpening(new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		    first.accountId(), LocalDate.of(2026, 7, 1), "3550000", 0L));
		var b = new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		    second.accountId(), LocalDate.of(2026, 10, 1), "500000", 0L);
		cashBalances.saveAccountOpening(user, property, a);
		cashBalances.saveAccountOpening(user, property, b);
		cashBalances.saveAccountOpening(user, property, b);
		var after = cashBalances.workspace(user, property, "2026-10");
		assertThat(after.accounts()).filteredOn(r -> r.id().equals(first.accountId())).singleElement().satisfies(r -> {
			assertThat(r.openingDate()).isEqualTo(a.cutoffDate());
			assertThat(r.balance()).isEqualTo("3550000");
		});
		assertThat(after.accounts()).filteredOn(r -> r.id().equals(second.accountId())).singleElement().satisfies(r -> {
			assertThat(r.openingDate()).isEqualTo(b.cutoffDate());
			assertThat(r.balance()).isEqualTo("500000");
		});
		assertThat(after.bankBalance()).isEqualTo("4050000");
		assertThat(after.buildings()).isEqualTo(before.buildings());
		assertThat(after.entries()).isEmpty();
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
		assertThat(count("opening_balance_batches")).isEqualTo(batches);
		assertThat(count("bank_opening_balances")).isEqualTo(2);
	}

	@Test
	void accountOpeningCorrectionsPreserveHistoryAndRejectStaleOrChangedRequests() {
		var account = bankAccountSettings.read(user, property).accountId();
		var a = new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		    LocalDate.of(2026, 10, 1), "0", 0L);
		cashBalances.saveAccountOpening(user, property, a);
		var b = new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		    LocalDate.of(2026, 10, 2), "4000000", 1L);
		cashBalances.saveAccountOpening(user, property, b);
		cashBalances.saveAccountOpening(user, property, b);
		assertThat(count("bank_opening_balances")).isEqualTo(2);
		assertThat(cashBalances.workspace(user, property, "2026-10").accounts()).singleElement().satisfies(r -> {
			assertThat(r.openingRevision()).isEqualTo(2);
			assertThat(r.openingBalance()).isEqualTo("4000000");
		});
		for (var invalid : List.of(
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        b.cutoffDate(), "5000000", 1L),
		    new BankingBalanceRequests.AccountOpening(b.id(), account, b.cutoffDate(),
		        "5000000", 1L)))
			assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, invalid)).isInstanceOfSatisfying(
			    BusinessException.class, e -> assertThat(e.code()).isEqualTo("BANK_OPENING_CONFLICT"));
		assertThatThrownBy(() -> jdbc.update("update bank_opening_balances set amount=1 where id=?", b.id()))
		    .isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.update("delete from bank_opening_balances where id=?", b.id()))
		    .isInstanceOf(DataAccessException.class);
		assertThat(count("bank_opening_balances")).isEqualTo(2);
	}

	@Test
	void accountOpeningUsesLaterBankReportedBalanceAndDoesNotLeakFutureBaselineIntoPastMonth() {
		var account = bankAccountSettings.read(user, property).accountId();
		var file = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,미분류입금,0,1000,501000");
		var preview = banking.preview(user, property, file);
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, null, null, null))));
		cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 10, 1), "500000", 0L));
		assertThat(cashBalances.workspace(user, property, "2026-10").accounts()).singleElement().satisfies(r -> {
			assertThat(r.balance()).isEqualTo("501000");
			assertThat(r.openingBalance()).isEqualTo("500000");
		});
		assertThat(cashBalances.workspace(user, property, "2026-09").accounts()).noneMatch(r -> r.balance() != null);
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 10, 15), "502000", 1L)))
		    .hasMessage("INITIAL_BALANCE_TRANSACTION_CONFLICT");
		assertThat(cashBalances.workspace(user, property, "2026-10").accounts()).singleElement()
		    .satisfies(r -> assertThat(r.balance()).isEqualTo("501000"));
	}

	@Test
	void accountOpeningRejectsFutureNegativeUnknownClosedAndUnauthorizedRequests() {
		var account = bankAccountSettings.read(user, property).accountId();
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비");
		bankAccountSettings.close(user, property, second.accountId(),
		    new BankAccountSettings.Close(second.updatedAt()));
		for (var invalid : List.of(
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 10, 16), "0", 0L),
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 10, 1), "-1", 0L),
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		        UUID.randomUUID(), LocalDate.of(2026, 10, 1), "0", 0L),
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(),
		        second.accountId(), LocalDate.of(2026, 10, 1), "0", 0L)))
			assertThatThrownBy(() -> cashBalances.saveAccountOpening(user, property, invalid))
			    .isInstanceOf(BusinessException.class);
		var outsider = users.saveAndFlush(User.create("외부관리자", null)).getId();
		assertThatThrownBy(() -> cashBalances.saveAccountOpening(outsider, property,
		    new BankingBalanceRequests.AccountOpening(UUID.randomUUID(), account,
		        LocalDate.of(2026, 10, 1), "0", 0L)))
		    .isInstanceOf(AuthException.class);
		assertThat(count("bank_opening_balances")).isZero();
	}

	/** 새 스키마와 기존 인계 자료 업그레이드 모두 기초 잔액·기준일을 보존합니다. */
	@Test
	void independentAccountOpeningMigrationPreservesExistingHandoverBalances() {
		registration.register(user, registrationOpeningRequest(true, "2026-10"));
		String schema = "account_opening_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261018050254").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts",
		    "opening_balance_batches", "bank_opening_balances"))
			copyPreviousTable(schema, table);
		List<Map<String, Object>> before = jdbc.queryForList(
		    "select id,amount,bank_account_id,batch_id from " + schema + ".bank_opening_balances order by id");
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		int pending = upgraded.info().pending().length;
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(pending);
		upgraded.validate();
		assertThat(jdbc.queryForList(
		    "select id,amount,bank_account_id,batch_id from " + schema + ".bank_opening_balances order by id"))
		    .isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".bank_opening_balances o join " + schema
		    + ".opening_balance_batches b on b.id=o.batch_id where o.cutoff_date=b.cutoff_date and o.revision=0 and o.recorded_by=b.created_by",
		    Long.class)).isEqualTo((long) before.size());
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 통장을 나중에 추가해도 기존 단일 통장 시절 확정한 잔고·이력을 같은 통장으로 보존합니다. */
	@Test
	void originalCashOpeningMigrationUsesAccountAtRegistrationAndPreservesHistory() {
		List<UUID> targets = manualIncomeBuildings();
		cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		        LocalDate.of(2026, 7, 1),
		        List.of(
		            new BankingBalanceRequests.OpeningCorrectionPart(targets.getFirst(),
		                "688582", 0L),
		            new BankingBalanceRequests.OpeningCorrectionPart(targets.getLast(),
		                "100000", 0L))));
		var first = bankAccountSettings.read(user, property).accountId();
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		String schema = "cash_scope_" + UUID.randomUUID().toString().replace("-", "");
		var previous = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261018052108").load();
		previous.migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "bank_accounts",
		    "building_cash_openings", "building_cash_opening_changes"))
			copyPreviousTable(schema, table);
		jdbc.update("update " + schema + ".bank_accounts set created_at='2026-06-01T00:00:00Z' where id=?", first);
		jdbc.update("update " + schema + ".bank_accounts set created_at='2026-10-18T00:00:00Z' where id=?", second);
		// 이전 스키마의 등록 시점을 고정하며 금액·정정 버전은 건드리지 않습니다.
		jdbc.execute(
		    "alter table " + schema + ".building_cash_openings disable trigger building_cash_openings_change_check");
		jdbc.execute("update " + schema + ".building_cash_openings set created_at='2026-07-01T00:00:00Z'");
		jdbc.execute(
		    "alter table " + schema + ".building_cash_openings enable trigger building_cash_openings_change_check");
		List<Map<String, Object>> before = jdbc.queryForList(
		    "select id,cutoff_date,amount,revision from " + schema + ".building_cash_openings order by id");
		List<Map<String, Object>> historyBefore = jdbc.queryForList(
		    "select id,opening_id,request_id,previous_revision,previous_amount,new_amount,changed_by from " + schema
		        + ".building_cash_opening_changes order by id");
		var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).load();
		upgraded.migrate();
		upgraded.validate();
		assertThat(jdbc.queryForList(
		    "select id,cutoff_date,amount,revision from " + schema + ".building_cash_openings order by id"))
		    .isEqualTo(before);
		assertThat(historyBefore).hasSize(2);
		assertThat(jdbc.queryForList(
		    "select id,opening_id,request_id,previous_revision,previous_amount,new_amount,changed_by from " + schema
		        + ".building_cash_opening_changes order by id"))
		    .isEqualTo(historyBefore);
		assertThat(jdbc.queryForList(
		    "select distinct bank_account_id from " + schema + ".building_cash_opening_changes", UUID.class))
		    .containsExactly(first);
		assertThat(
		    jdbc.queryForList("select distinct bank_account_id from " + schema + ".building_cash_openings", UUID.class))
		    .containsExactly(first);
		assertThat(jdbc.queryForObject(
		    "select count(*) from " + schema + ".building_cash_openings where bank_account_id=?", Long.class, second))
		    .isZero();
		jdbc.execute("drop schema " + schema + " cascade");
	}

	/** 통장 소속이 미정인 기존 확정값은 초안으로 표시하고 명시적인 통장별 확정 전에는 잔고로 복제하지 않습니다. */
	@Test
	void unassignedLegacyOpeningIsOfferedForExplicitConfirmationWithoutLosingOriginal() {
		List<UUID> targets = manualIncomeBuildings();
		var first = bankAccountSettings.read(user, property).accountId();
		addAccount("090", "카카오뱅크", "3333012345678", "예비비");
		var view = cashBalances.workspace(user, property, "2026-10", first);
		assertThat(view.legacyOpening()).isNotNull();
		assertThat(view.legacyOpening().buildings()).hasSize(2);
		assertThat(view.buildings())
		    .allMatch(b -> b.openingBalance() == null && b.balance() == null && "OPENING_REQUIRED".equals(b.status()));
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(
		    view.legacyOpening().cutoffDate(),
		    view.legacyOpening().buildings().stream().map(
		        b -> new BankingBalanceRequests.OpeningPart(b.buildingId(), b.amount()))
		        .toList(),
		    first));
		var confirmed = cashBalances.workspace(user, property, "2026-10", first);
		assertThat(confirmed.legacyOpening()).isNull();
		assertThat(confirmed.buildings()).allMatch(b -> "READY".equals(b.status()));
		assertThat(jdbc.queryForObject(
		    "select count(*) from building_cash_openings where property_id=? and bank_account_id is null", Long.class,
		    property)).isEqualTo((long) targets.size());
	}

	/** 같은 동이라도 통장별 기준일·보유금·입출금을 분리하고 전체는 각각 계산한 결과를 합산합니다. */
	@Test
	void scopesBuildingOpeningsMovementsAndCorrectionsByBankAccount() {
		List<UUID> targets = manualIncomeBuildings();
		var first = bankAccountSettings.read(user, property).accountId();
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		var a = new BankingBalanceRequests.Opening(LocalDate.of(2026, 7, 1),
		    List.of(
		        new BankingBalanceRequests.OpeningPart(targets.getFirst(), "1000000"),
		        new BankingBalanceRequests.OpeningPart(targets.getLast(), "500000")),
		    first);
		var b = new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		    List.of(new BankingBalanceRequests.OpeningPart(targets.getFirst(), "200000"),
		        new BankingBalanceRequests.OpeningPart(targets.getLast(), "300000")),
		    second);
		cashBalances.saveOpenings(user, property, a);
		cashBalances.saveOpenings(user, property, b);
		cashBalances.saveOpenings(user, property, b);
		var split = new BankingRequests.Expense("동별 입금", null, "AMOUNT", false,
		    List.of(
		        new BankingRequests.Allocation(targets.getFirst(), null, "70000", null),
		        new BankingRequests.Allocation(targets.getLast(), null, "30000", null)));
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "100000", second, "SHARED", "동별 분담금", "동별 입금", null, split));
		var firstView = cashBalances.workspace(user, property, "2026-10", first);
		var secondView = cashBalances.workspace(user, property, "2026-10", second);
		assertThat(firstView.accountId()).isEqualTo(first);
		assertThat(firstView.cutoffDate()).isEqualTo(a.cutoffDate());
		assertThat(firstView.buildings()).extracting(r -> r.balance()).containsExactlyInAnyOrder("1000000", "500000");
		assertThat(firstView.entries()).isEmpty();
		assertThat(secondView.accountId()).isEqualTo(second);
		assertThat(secondView.cutoffDate()).isEqualTo(b.cutoffDate());
		assertThat(secondView.buildings()).extracting(r -> r.balance()).containsExactlyInAnyOrder("270000", "330000");
		assertThat(secondView.entries()).hasSize(2).allMatch(e -> second.equals(e.accountId()));
		var all = cashBalances.workspace(user, property, "2026-10");
		assertThat(all.cutoffDate()).isNull();
		assertThat(all.buildings()).extracting(r -> r.balance()).containsExactlyInAnyOrder("1270000", "830000");
		var correction = new BankingBalanceRequests.OpeningCorrection(UUID.randomUUID(),
		    a.cutoffDate(),
		    List.of(
		        new BankingBalanceRequests.OpeningCorrectionPart(targets.getFirst(),
		            "1100000", 0L),
		        new BankingBalanceRequests.OpeningCorrectionPart(targets.getLast(),
		            "500000", 0L)),
		    first);
		cashBalances.correctOpenings(user, property, correction);
		cashBalances.correctOpenings(user, property, correction);
		assertThat(cashBalances.workspace(user, property, "2026-10", second).buildings())
		    .isEqualTo(secondView.buildings());
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings()).extracting(r -> r.balance())
		    .containsExactlyInAnyOrder("1370000", "830000");
		assertThat(jdbc.queryForObject("select count(*) from building_cash_opening_changes where bank_account_id=?",
		    Long.class, first)).isEqualTo(2);
		assertThatThrownBy(() -> cashBalances.correctOpenings(user, property,
		    new BankingBalanceRequests.OpeningCorrection(correction.id(), b.cutoffDate(),
		        correction.buildings(), second)))
		    .isInstanceOfSatisfying(BusinessException.class,
		        e -> assertThat(e.code()).isEqualTo("CASH_OPENING_CONFLICT"));
		addAccount("020", "우리은행", "100200300400", "추가 통장");
		assertThat(cashBalances.workspace(user, property, "2026-10").buildings())
		    .allMatch(r -> r.balance() == null && "OPENING_REQUIRED".equals(r.status()));
		assertThat(cashBalances.workspace(user, property, "2026-10", first).buildings())
		    .allMatch(r -> "READY".equals(r.status()));
	}

	/** 조회일·거래일이 아니라 실제 저장·업로드·취소 시각을 보존하고 다른 통장 변경은 섞지 않습니다. */
	@Test
	void accountDataUpdateTimestampSurvivesReadsAndTracksActualWrites() {
		UUID account = bankAccountSettings.read(user, property).accountId();
		jdbc.update("insert into bank_opening_balances(id,property_id,bank_account_id,cutoff_date,amount,revision,"
		    + "recorded_by,recorded_at) values (?,?,?,date '2026-09-30',500000,1,?,?)",
		    UUID.randomUUID(), property, account, user, OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
		Instant openingAt = clock.instant();
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().lastUpdatedAt())
		    .isEqualTo(openingAt);
		clock.advance(Duration.ofDays(1));
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().lastUpdatedAt())
		    .isEqualTo(openingAt);
		UUID receipt = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(receipt, null, LocalDate.of(2026, 10, 15),
		    "10000", account, "OTHER", "수동 입금", "자료 갱신", null, null));
		Instant savedAt = clock.instant();
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().lastUpdatedAt())
		    .isEqualTo(savedAt);
		clock.advance(Duration.ofHours(1));
		service.cancel(user, property, receipt, "등록 취소");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().lastUpdatedAt())
		    .isEqualTo(clock.instant());
		Instant canceledAt = clock.instant();
		clock.advance(Duration.ofDays(1));
		UUID other = addAccount("090", "카카오뱅크", "3333012345678", "다른 통장").accountId();
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "10000", other, "OTHER", "다른 통장 입금", "자료 갱신", null, null));
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().stream()
		    .filter(row -> account.equals(row.id())).findFirst().orElseThrow().lastUpdatedAt()).isEqualTo(canceledAt);
		service.importFile(user, property, bank("은행업로드", "20000"));
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().stream()
		    .filter(row -> account.equals(row.id())).findFirst().orElseThrow().lastUpdatedAt()).isEqualTo(clock.instant());
	}

	/** 동이 없어도 수동 입출금으로 장부가 변하며 직접 확인·다른 통장·동별 설정과 분리합니다. */
	@Test
	void accountLedgerUsesPostedTransactionsAndKeepsBankChecksAsReference() {
		UUID account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "500000");
		jdbc.update("update bank_accounts set valid_from=date '2026-08-01' where id=?", account);
		balanceChecks.create(user, property, new BankBalanceCheckRequests.Create(UUID.randomUUID(), account,
		    "700000", OffsetDateTime.parse("2026-10-14T09:00:00+09:00"), "BANK_APP", null));
		UUID income = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(income, null, LocalDate.of(2026, 10, 15),
		    "100000", account, "OTHER", "분담금", "수입", null, null));
		var withoutBuildings = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(withoutBuildings.buildings()).isEmpty();
		assertThat(withoutBuildings.accounts().getFirst().calculatedBalance()).isEqualTo("600000");
		List<UUID> targets = manualIncomeBuildings();
		banking.manualExpense(user, property,
		    manualExpenseRequest(UUID.randomUUID(), account, LocalDate.of(2026, 10, 15), "20000", targets));
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.accounts()).singleElement().satisfies(row -> {
			assertThat(row.calculatedBalance()).isEqualTo("580000");
			assertThat(row.balance()).isEqualTo("700000");
			assertThat(row.confirmation().source()).isEqualTo("DIRECT_CHECK");
		});
		assertThat(count("bank_transactions")).isZero();
		UUID second = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		seedAccountOpening(second, "150000");
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "2000", second, "OTHER", "이자", "수입", null, null));
		var all = cashBalances.workspace(user, property, "2026-10");
		assertThat(all.accounts()).filteredOn(row -> row.id().equals(account)).singleElement()
		    .satisfies(row -> assertThat(row.calculatedBalance()).isEqualTo("580000"));
		assertThat(all.accounts()).filteredOn(row -> row.id().equals(second)).singleElement()
		    .satisfies(row -> assertThat(row.calculatedBalance()).isEqualTo("152000"));
		service.cancel(user, property, income, "오입력");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst()
		    .calculatedBalance()).isEqualTo("480000");
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 9, 15),
		    "1000", account, "OTHER", "과거 입금", "수입", null, null));
		assertThat(cashBalances.workspace(user, property, "2026-09", account).accounts().getFirst()
		    .calculatedBalance()).isEqualTo("500000");
		assertThat(cashBalances.workspace(user, property, "2026-08", account).accounts().getFirst()
		    .calculatedBalance()).isEqualTo("499000");
	}

	/** 은행 직접 확인만 있는 경우 그 참고값을 장부 계산 시작값으로 승격하지 않습니다. */
	@Test
	void accountLedgerDoesNotPromoteBankCheckToCurrentMoney() {
		manualIncomeBuildings();
		UUID account = bankAccountSettings.read(user, property).accountId();
		balanceChecks.create(user, property, new BankBalanceCheckRequests.Create(UUID.randomUUID(), account,
		    "123000", OffsetDateTime.parse("2026-10-14T09:00:00+09:00"), "BANK_APP", null));
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.accounts()).singleElement().satisfies(row -> {
			assertThat(row.balance()).isEqualTo("123000");
			assertThat(row.calculatedBalance()).isNull();
			assertThat(row.calculationBasisDate()).isNull();
			assertThat(row.calculationSource()).isEqualTo("UNAVAILABLE");
		});
	}

	/** 은행 파일이 없어도 통장별 기준값과 수동 동별 입금을 계산하고, 실제 은행 확인값은 별도로 둡니다. */
	@Test
	void accountCalculationIncludesConfirmedManualIncomeWithoutClaimingBankVerification() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "1500000");
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(
		            new BankingBalanceRequests.OpeningPart(targets.getFirst(),
		                "1000000"),
		            new BankingBalanceRequests.OpeningPart(targets.getLast(), "500000")),
		        account));
		var split = new BankingRequests.Expense("동별 입금", null, "AMOUNT", false,
		    List.of(
		        new BankingRequests.Allocation(targets.getFirst(), null, "11455", null),
		        new BankingRequests.Allocation(targets.getLast(), null, "11455", null)));
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 10, 15),
		    "22910", account, "SHARED", "분담금", "동별 입금", null, split));
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.bankBalance()).isEqualTo("1500000");
		assertThat(view.accounts()).singleElement().satisfies(a -> {
			assertThat(a.balance()).isEqualTo("1500000");
			assertThat(a.asOf()).contains("2026-09-30");
			assertThat(a.calculatedBalance()).isEqualTo("1522910");
			assertThat(a.calculationBasisDate()).isEqualTo(LocalDate.of(2026, 9, 30));
		});
		UUID other = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(other, null, LocalDate.of(2026, 10, 15), "30000",
		    account, "OTHER", "외부 분담금", "수리비", null, null));
		var withOther = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(withOther.accounts().getFirst().calculatedBalance()).isEqualTo("1552910");
		assertThat(withOther.buildings()).isEqualTo(view.buildings());
		service.cancel(user, property, other, "오입력");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance())
		    .isEqualTo("1522910");
		UUID extra = UUID.randomUUID();
		jdbc.update(
		    "insert into buildings(id,property_id,name,sort_order,status,created_at,updated_at) values (?,?,?,3,'ACTIVE',now(),now())",
		    extra, property, "104동");
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance())
		    .isEqualTo("1522910");
	}

	/** 원본·이체는 전액, 미연결 수동 기타 입금은 한 번 반영하고 기준일 이전 월은 역산합니다. */
	@Test
	void accountCalculationPreservesActualSnapshotAndCountsRawTransfersWithoutDuplicatingReceipt() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		seedAccountOpening(account, "1000000");
		jdbc.update("update bank_accounts set valid_from=date '2026-08-01' where id=?", account);
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(
		            new BankingBalanceRequests.OpeningPart(targets.getFirst(),
		                "1000000"),
		            new BankingBalanceRequests.OpeningPart(targets.getLast(), "0")),
		        account));
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,계좌 이체,0,5000,1005000\n2026-10-15 10:00:00,계좌 이체,2000,0,1003000");
		var preview = banking.preview(user, property, file, account);
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        preview.rows().stream().map(r -> new BankingRequests.Selection(r.id(),
		            null, null, null, null, null, true)).toList(),
		        account));
		UUID manual = UUID.randomUUID();
		service.manual(user, property, new PaymentRequests.Manual(manual, null, LocalDate.of(2026, 10, 15), "10000",
		    account, "OTHER", "분담금", "수리비", null, null));
		var view = cashBalances.workspace(user, property, "2026-10", account);
		assertThat(view.bankBalance()).isEqualTo("1003000");
		assertThat(view.accounts().getFirst().calculatedBalance()).isEqualTo("1013000");
		assertThat(view.entries()).isEmpty();
		assertThat(view.buildings()).extracting(b -> b.balance()).containsExactlyInAnyOrder("1000000", "0");
		var matchingFile = csv("거래일시,적요,출금액,입금액,잔액\n2026-10-15 11:00:00,분담금,0,10000,1013000");
		var matchingPreview = banking.preview(user, property, matchingFile, account);
		var imported = banking.upload(user, property, matchingFile,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(
		            matchingPreview.rows().getFirst().id(), null, null, null, null)),
		        account));
		var bankReceipt = imported.rows().stream().filter(r -> r.amount().equals("10000")).findFirst().orElseThrow()
		    .paymentId();
		service.link(user, property, bankReceipt, manual);
		assertThat(cashBalances.workspace(user, property, "2026-10", account).accounts().getFirst().calculatedBalance())
		    .isEqualTo("1013000");
		service.manual(user, property, new PaymentRequests.Manual(UUID.randomUUID(), null, LocalDate.of(2026, 9, 15),
		    "1000", account, "OTHER", "기존 분담금", "수리비", null, null));
		assertThat(cashBalances.workspace(user, property, "2026-09", account).accounts().getFirst().calculatedBalance())
		    .isEqualTo("1000000");
		assertThat(cashBalances.workspace(user, property, "2026-08", account).accounts().getFirst().calculatedBalance())
		    .isEqualTo("999000");
	}

	/** 뒤늦게 앱에 등록한 통장도 실제 시작 근거 전에는 선택·합산하지 않으며 오래된 선택은 전체로 복원합니다. */
	@Test
	void excludesNewAccountBeforeFirstUseFromOptionsAndBuildingTotals() {
		List<UUID> targets = manualIncomeBuildings();
		var first = bankAccountSettings.read(user, property).accountId();
		jdbc.update("update bank_accounts set valid_from=date '2026-07-01' where id=?", first);
		var second = addAccount("090", "카카오뱅크", "3333012345678", "예비비").accountId();
		seedAccountOpening(second, "1500000");
		cashBalances.saveOpenings(user, property, new BankingBalanceRequests.Opening(
		    LocalDate.of(2026, 7, 1),
		    List.of(new BankingBalanceRequests.OpeningPart(targets.getFirst(), "100000"),
		        new BankingBalanceRequests.OpeningPart(targets.getLast(), "200000")),
		    first));
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(
		            new BankingBalanceRequests.OpeningPart(targets.getFirst(),
		                "1000000"),
		            new BankingBalanceRequests.OpeningPart(targets.getLast(), "500000")),
		        second));
		var august = cashBalances.workspace(user, property, "2026-08");
		assertThat(august.accounts()).extracting(a -> a.id()).containsExactly(first);
		assertThat(august.cutoffDate()).isEqualTo(LocalDate.of(2026, 7, 1));
		assertThat(august.buildings()).extracting(b -> b.balance()).containsExactlyInAnyOrder("100000", "200000");
		var staleSelection = cashBalances.workspace(user, property, "2026-08", second);
		assertThat(staleSelection.accountId()).isNull();
		assertThat(staleSelection.buildings()).isEqualTo(august.buildings());
		assertThat(staleSelection.accounts()).isEqualTo(august.accounts());
		// 전월 말 기준 잔고만 입력해도 10월 등록 계좌가 9월 선택 목록에 생기지 않습니다.
		assertThat(cashBalances.workspace(user, property, "2026-09", second).accountId()).isNull();
		var october = cashBalances.workspace(user, property, "2026-10", second);
		assertThat(october.accountId()).isEqualTo(second);
		assertThat(october.accounts()).filteredOn(a -> second.equals(a.id())).singleElement()
		    .satisfies(a -> assertThat(a.calculatedBalance()).isEqualTo("1500000"));
		assertThat(october.buildings()).extracting(b -> b.balance()).containsExactlyInAnyOrder("1000000", "500000");
		// 실제 과거 원본을 나중에 가져온 경우에는 그 사용 근거가 있는 월부터 정상 조회합니다.
		var file = kakaoFile(csv("거래일시,적요,출금액,입금액,잔액\n2026-08-15 09:00:00,과거 입금,0,1000,1499000"));
		var preview = banking.preview(user, property, file, second);
		banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(preview.rows().getFirst().id(),
		            null, null, null, null)),
		        second));
		var importedHistory = cashBalances.workspace(user, property, "2026-08", second);
		assertThat(importedHistory.accountId()).isEqualTo(second);
		assertThat(importedHistory.accounts()).filteredOn(a -> second.equals(a.id())).singleElement()
		    .satisfies(a -> assertThat(a.balance()).isEqualTo("1499000"));
		assertThat(cashBalances.workspace(user, property, "2026-07").accounts()).extracting(a -> a.id())
		    .containsExactly(first);
	}

	/** 해당 월에 사용 근거가 있는 통장이 없으면 이후 잔고나 가짜 0원 동별 합계를 만들지 않습니다. */
	@Test
	void monthBeforeAnyAccountUseHasNoAccountOrBuildingBalance() {
		List<UUID> targets = manualIncomeBuildings();
		var account = bankAccountSettings.read(user, property).accountId();
		cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 9, 30),
		        List.of(
		            new BankingBalanceRequests.OpeningPart(targets.getFirst(),
		                "1000000"),
		            new BankingBalanceRequests.OpeningPart(targets.getLast(), "500000")),
		        account));
		var before = cashBalances.workspace(user, property, "2026-08", account);
		assertThat(before.accountId()).isNull();
		assertThat(before.accounts()).isEmpty();
		assertThat(before.buildings()).isEmpty();
		assertThat(before.cutoffDate()).isNull();
		assertThat(before.bankBalance()).isNull();
	}

	@Test
	void scopedBuildingOpeningRejectsForeignAccountAndIncompleteTargetsWithoutChangingOtherBank() {
		List<UUID> targets = manualIncomeBuildings();
		var own = bankAccountSettings.read(user, property).accountId();
		List<BankingBalanceRequests.OpeningPart> rows = List
		    .of(new BankingBalanceRequests.OpeningPart(targets.getFirst(), "100"));
		assertThatThrownBy(() -> cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 10, 1), rows,
		        UUID.randomUUID())))
		    .isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> cashBalances.saveOpenings(user, property,
		    new BankingBalanceRequests.Opening(LocalDate.of(2026, 10, 1), rows, own)))
		    .isInstanceOf(BusinessException.class);
		assertThat(jdbc.queryForObject("select count(*) from building_cash_openings where bank_account_id is not null",
		    Long.class)).isZero();
		assertThatThrownBy(() -> cashBalances.workspace(user, property, "2026-10", UUID.randomUUID()))
		    .isInstanceOf(BusinessException.class);
	}

	/** 미지원 은행에는 공통 XLSX만 허용하고 기존 수납 호환 경로의 은행 원본 제한은 유지합니다. */
	@Test
	void unsupportedBankRequiresCommonXlsxWhileLegacyEndpointsRemainRestricted() {
		jdbc.update("update bank_accounts set bank_code='032',bank_name='하나은행' where property_id=?", property);
		var account = bankAccountSettings.read(user, property).accountId();
		var file = bank("김대표", "50000");
		assertThat(banking.workspace(user, property).accounts()).singleElement().satisfies(a -> {
			assertThat(a.bankCode()).isEqualTo("032");
			assertThat(a.importSupport().enabled()).isFalse();
		});
		assertThatThrownBy(() -> banking.preview(user, property, file, account)).isInstanceOf(BusinessException.class)
		    .hasMessage("INVALID_BANK_FILE");
		assertThatThrownBy(() -> banking.upload(user, property, file,
		    new BankingRequests.Import(
		        List.of(new BankingRequests.Selection(UUID.randomUUID(), null, null,
		            null, null)),
		        account)))
		    .isInstanceOf(BusinessException.class).hasMessage("INVALID_BANK_FILE");
		assertThatThrownBy(() -> service.preview(user, property, file)).isInstanceOf(BusinessException.class)
		    .hasMessage("BANK_IMPORT_UNSUPPORTED");
		assertThatThrownBy(() -> service.importFile(user, property, file)).isInstanceOf(BusinessException.class)
		    .hasMessage("BANK_IMPORT_UNSUPPORTED");
		assertThat(count("bank_transactions")).isZero();
		assertThat(count("payments")).isZero();
	}

	/** 같은 날·상대·금액도 다른 일시와 잔액이면 각각 수납하고 다시 가져올 때만 제외합니다. */
	@Test
	void retainsSeparateDepositsAndDeduplicatesTheirReimport() {
		var file = csv(
		    "거래일시,적요,출금액,입금액,잔액\n2026-10-15 09:00:00,김대표,0,30000,100000\n2026-10-15 10:00:00,김대표,0,30000,130000");
		var preview = banking.preview(user, property, file);
		assertThat(preview.rows()).hasSize(2);
		assertThat(preview.rows().getFirst().id()).isNotEqualTo(preview.rows().getLast().id());
		service.importFile(user, property, file);
		assertThat(count("bank_transactions")).isEqualTo(2);
		assertThat(service.workspace(user, property).payments()).hasSize(2)
		    .allMatch(p -> p.status().equals("CONFIRMED"));
		assertThat(banking.preview(user, property, file).duplicateCount()).isEqualTo(2);
		service.importFile(user, property, file);
		assertThat(count("bank_transactions")).isEqualTo(2);
	}

	/** 농협 음수 출금은 은행 잔액 증가로 저장하되 같은 주민 이름이어도 자동 세대 수납하지 않습니다. */
	@Test
	void importsNegativeNhWithdrawalAsPendingIncreaseWithOriginalSign() throws Exception {
		jdbc.update("update bank_accounts set bank_code='011' where property_id=?", property);
		try (var workbook = new HSSFWorkbook();
		    var bytes = new ByteArrayOutputStream()) {
			var sheet = workbook.createSheet("거래");
			List<String> headers = List.of("구분", "거래일자", "출금금액(원)", "입금금액(원)", "거래 후 잔액(원)", "거래내용", "거래기록사항", "거래점",
			    "거래시간", "이체메모", "거래메모");
			var header = sheet.createRow(0);
			for (int index = 0; index < headers.size(); index++)
				header.createCell(index).setCellValue(headers.get(index));
			for (int index = 0; index < 2; index++) {
				var row = sheet.createRow(index + 1);
				List<String> cells = List.of("" + (index + 1), "2026/10/15", index == 0 ? "0" : "-5000",
				    index == 0 ? "50000" : "0", index == 0 ? "150000" : "155000", "거래 종류", "김대표", "검증점",
				    index == 0 ? "09:00:00" : "10:00:00", "", "");
				for (int column = 0; column < cells.size(); column++)
					row.createCell(column).setCellValue(cells.get(column));
			}
			workbook.write(bytes);
			var file = new MockMultipartFile("file", "농협.xls", "application/vnd.ms-excel", bytes.toByteArray());
			var preview = banking.preview(user, property, file);
			assertThat(preview.rows()).hasSize(2);
			assertThat(preview.rows()).filteredOn(r -> r.amount().equals("5000")).singleElement()
			    .satisfies(r -> assertThat(r.unitId()).isEmpty());
			var saved = service.importFile(user, property, file);
			assertThat(saved.payments()).filteredOn(p -> p.amount().equals("5000")).singleElement().satisfies(p -> {
				assertThat(p.status()).isEqualTo("PENDING");
				assertThat(p.memo()).contains("은행 원문 출금금액(원): -5000");
			});
			assertThat(saved.payments()).filteredOn(p -> p.amount().equals("50000")).singleElement()
			    .satisfies(p -> assertThat(p.status()).isEqualTo("CONFIRMED"));
			assertThat(cashBalances.workspace(user, property, "2026-10").bankBalance()).isEqualTo("155000");
			assertThat(count("expenses")).isZero();
			var afterBatch = service.confirmMatches(user, property);
			assertThat(afterBatch.payments()).filteredOn(p -> p.amount().equals("5000")).singleElement()
			    .satisfies(p -> {
				    assertThat(p.status()).isEqualTo("PENDING");
				    assertThat(p.unitId()).isEmpty();
			    });
			assertThat(banking.preview(user, property, file).duplicateCount()).isEqualTo(2);
		}
	}

	private String sharedCode(UUID property, UUID actor) {
		return joinCodes.issue(actor, property).token();
	}
	@Autowired
	ResidentJoinCodeService joinCodes;

	@Autowired
	ResidentInvitationService personalInvites;

	@Test
	void personalCodeAcceptsWithoutPhoneAndRejectsOtherAccountReuse() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		jdbc.update("update residents set phone_encrypted=null,phone_hmac=null,phone_last4=null where id=?", person);
		var issued = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("개인 초대 수락", null)).getId();
		assertThat(issued.expiresAt().toInstant()).isEqualTo(clock.instant().plusSeconds(1800));
		var input = new ResidentInvitations.Claim(issued.token(), false, null, null,
		    null);
		assertThat(personalInvites.preview(joining, issued.token()).phoneLast4()).isNull();
		assertThat(personalInvites.accept(joining, input).status()).isEqualTo("APPROVED");
		assertThat(redis.hasKey("membership:invitation:resident:" + issued.id())).isFalse();
		assertThat(personalInvites.accept(joining, input).status()).isEqualTo("APPROVED");
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person))
		    .isEqualTo(joining);
		assertThat(jdbc.queryForObject(
		    "select count(*) from property_members where property_id=? and user_id=? and role='RESIDENT'",
		    Integer.class, property, joining)).isEqualTo(1);
		UUID another = users.saveAndFlush(User.create("다른 초대 사용자", null)).getId();
		assertThatThrownBy(() -> personalInvites.accept(another, input)).isInstanceOf(BusinessException.class);
	}

	@Test
	void correctionsKeepRosterUntouchedUntilChiefApproves() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var issued = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("정정 신청", null)).getId();
		var input = new ResidentInvitations.Claim(issued.token(), true, "정정한 이름",
		    "KEEP", null);
		assertThat(personalInvites.accept(joining, input).status()).isEqualTo("CHANGE_REQUESTED");
		assertThat(redis.hasKey("membership:invitation:resident:" + issued.id())).isFalse();
		clock.set(clock.instant().plusSeconds(1800));
		assertThat(jdbc.queryForObject("select name from residents where id=?", String.class, person)).isEqualTo("김대표");
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person)).isNull();
		var pending = personalInvites.workspace(user, property).invitations().getFirst();
		personalInvites.review(user, property, pending.id(),
		    new ResidentInvitations.Review(pending.revision()), true);
		assertThat(jdbc.queryForObject("select name from residents where id=?", String.class, person))
		    .isEqualTo("정정한 이름");
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person))
		    .isEqualTo(joining);
	}

	/** 기존 운영 번호의 동의는 개인 초대 정정과 관리자 승인에도 재수집하지 않고 이어집니다. */
	@Test
	void personalPhoneCorrectionPreservesLegacyConsentWithoutAnotherCheckbox() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		jdbc.update("update residents set phone_encrypted=?, phone_hmac=?, phone_last4=?, phone_consent=true, phone_consent_source='LEGACY_IMPORT', phone_consent_recorded_at=?, phone_consent_recorded_by=null, phone_consent_notice_version=null where id=?",
			    phoneSecurity.encrypt("+821012345678"), phoneSecurity.hmac("+821012345678"), phoneSecurity.last4("+821012345678"),
		    OffsetDateTime.now(clock), person);
		var original = jdbc.queryForMap("select phone_consent, phone_consent_source, phone_consent_recorded_at, phone_consent_recorded_by, phone_consent_notice_version from residents where id=?", person);
		var issued = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("기존 동의 번호 정정", null)).getId();
		assertThat(personalInvites.preview(joining, issued.token()).phoneConsent()).isTrue();
		var input = new ResidentInvitations.Claim(issued.token(), true, "김대표", "SET", "01098765432");
		assertThat(personalInvites.accept(joining, input).status()).isEqualTo("CHANGE_REQUESTED");
		assertThat(jdbc.queryForMap("select phone_consent, phone_consent_source, phone_consent_recorded_at, phone_consent_recorded_by, phone_consent_notice_version from resident_invitations where id=?", issued.id())).isEqualTo(original);
		var pending = personalInvites.workspace(user, property).invitations().getFirst();
		personalInvites.review(user, property, pending.id(), new ResidentInvitations.Review(pending.revision()), true);
		assertThat(jdbc.queryForObject("select phone_last4 from residents where id=?", String.class, person)).isEqualTo("5432");
		assertThat(jdbc.queryForMap("select phone_consent, phone_consent_source, phone_consent_recorded_at, phone_consent_recorded_by, phone_consent_notice_version from residents where id=?", person)).isEqualTo(original);
	}

	@Test
	void reissueRevokesOldPersonalCodeAndExpiredCodesCannotBeAccepted() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var first = personalInvites.issue(user, property, person);
		var second = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("만료 확인", null)).getId();
		assertThatThrownBy(() -> personalInvites.preview(joining, first.token())).isInstanceOf(BusinessException.class);
		jdbc.update(
		    "update resident_invitations set created_at=created_at-interval '2 days',expires_at=created_at-interval '1 day' where id=?",
		    second.id());
		assertThatThrownBy(() -> personalInvites.accept(joining,
		    new ResidentInvitations.Claim(second.token(), false, null, null, null)))
		    .isInstanceOf(BusinessException.class);
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person)).isNull();
	}

	@Test
	void sharedCodeStoresRequiredNameAndOptionalPhoneAndRejectsRevokedCode() {
		String code = sharedCode(property, user);
		UUID joining = users.saveAndFlush(User.create("공통 가입", null)).getId();
		var result = signupRequests.request(joining, property,
		    new SignupRequests.Create(unit, "신청한 실명", null, code));
		assertThat(
		    jdbc.queryForObject("select applicant_name from membership_requests where id=?", String.class, result.id()))
		    .isEqualTo("신청한 실명");
		assertThat(jdbc.queryForObject("select request_phone_last4 from membership_requests where id=?", String.class,
		    result.id())).isNull();
		joinCodes.revoke(user, property);
		assertThatThrownBy(() -> signupRequests.request(joining, property,
		    new SignupRequests.Create(unit, "신청한 실명", null, code)))
		    .isInstanceOf(BusinessException.class);
	}

	@Test
	void personalInvitationReopensSameCodeWithoutExtendingDeadlineOrReplacingLink() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var issued = personalInvites.issue(user, property, person);
		var opened = personalInvites.share(user, property, issued.id());
		assertThat(opened).isEqualTo(issued);
		assertThat(personalInvites.share(user, property, issued.id())).isEqualTo(issued);
		String key = "membership:invitation:resident:" + issued.id();
		assertThat(redis.<String, String>opsForHash().get(key, "encrypted")).doesNotContain(issued.token());
		assertThat(redis.getExpire(key)).isBetween(1790L, 1800L);
		assertThat(jdbc.queryForObject("select count(*) from resident_invitations where property_id=?", Integer.class,
		    property)).isEqualTo(1);
		UUID outsider = users.saveAndFlush(User.create("초대 조회 권한 없음", null)).getId();
		assertThatThrownBy(() -> personalInvites.share(outsider, property, issued.id()))
		    .isInstanceOf(AuthException.class);
		UUID joining = users.saveAndFlush(User.create("기존 링크 이용", null)).getId();
		assertThat(personalInvites.preview(joining, issued.token()).status()).isEqualTo("ISSUED");
	}

	@Test
	void lostRedisInvitationCannotBeRestoredOrAcceptedFromDatabaseHash() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var issued = personalInvites.issue(user, property, person);
		redis.delete("membership:invitation:resident:" + issued.id());
		assertThatThrownBy(() -> personalInvites.share(user, property, issued.id()))
		    .isInstanceOf(BusinessException.class).hasMessage("INVALID_INVITATION");
		assertThatThrownBy(() -> personalInvites.restore(user, property, issued.id(),
		    ResidentInviteCode.create("R"))).isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> personalInvites.restore(user, property, issued.id(), issued.token()))
		    .isInstanceOf(BusinessException.class).hasMessage("INVALID_INVITATION");
		assertThat(jdbc.queryForObject("select count(*) from resident_invitations where property_id=?", Integer.class,
		    property)).isEqualTo(1);
		UUID joining = users.saveAndFlush(User.create("기존 링크 수락", null)).getId();
		assertThatThrownBy(() -> personalInvites.accept(joining,
		    new ResidentInvitations.Claim(issued.token(), false, null, null, null))
		).isInstanceOf(BusinessException.class).hasMessage("INVALID_INVITATION");
		assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person)).isNull();
	}

	@Test
	void reopeningRevokedOrUsedInvitationIsRejectedAndClearsProtectedCode() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var first = personalInvites.issue(user, property, person);
		var second = personalInvites.issue(user, property, person);
		assertThatThrownBy(() -> personalInvites.share(user, property, first.id()))
		    .isInstanceOf(BusinessException.class);
		assertThat(redis.hasKey("membership:invitation:resident:" + first.id())).isFalse();
		UUID joining = users.saveAndFlush(User.create("초대 이용", null)).getId();
		personalInvites.accept(joining,
		    new ResidentInvitations.Claim(second.token(), false, null, null, null));
		assertThatThrownBy(() -> personalInvites.share(user, property, second.id()))
		    .isInstanceOf(BusinessException.class);
		assertThat(redis.hasKey("membership:invitation:resident:" + second.id())).isFalse();
	}

	@Test
	void managerHasOperationalParityButCannotPromoteResidentsOrGrantManagerInvitations() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		var original = bankAccountSettings.read(user, property);
		jdbc.update("update property_members set role='MANAGER' where property_id=? and user_id=?", property, user);
		assertThat(service.workspace(user, property).propertyId()).isEqualTo(property);
		assertThat(banking.workspace(user, property).propertyId()).isEqualTo(property);
		assertThat(residentLists.list(user, property).residents()).isNotEmpty();
		var corrected = bankAccountSettings.correct(user, property,
		    new BankAccountSettings.Request(original.accountId(), original.updatedAt(),
		        "004", "국민은행", "00099998888", "부담당자 정정"));
		assertThat(corrected.holderName()).isEqualTo("부담당자 정정");
		UUID payment = manual("50000");
		assertThat(payment).isNotNull();
		var issued = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("부담당자 초대 주민", null)).getId();
		personalInvites.accept(joining,
		    new ResidentInvitations.Claim(issued.token(), false, null, null, null));
		assertThat(residentManagement.detail(user, property, person).serviceRole()).isEqualTo("RESIDENT");
		assertThatThrownBy(() -> memberManagement.changeResidentRole(user, property, person,
		    new MemberRequests.Role(
		        PropertyMemberRole.MANAGER,
		        PropertyMemberRole.RESIDENT)))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> memberManagement.issue(user, property, null)).isInstanceOf(AuthException.class);
		assertThat(jdbc.queryForObject("select role from property_members where property_id=? and user_id=?",
		    String.class, property, joining)).isEqualTo("RESIDENT");
	}

	@Test
	void managerCannotModifyOrDeleteChiefDirectlyOrThroughUnitDeletion() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class,
		    property);
		jdbc.update("update residents set user_id=? where id=?", user, person);
		UUID deputy = users.saveAndFlush(User.create("부담당자", null)).getId();
		jdbc.update(
		    "insert into property_members(id,property_id,user_id,role,status,joined_at,created_at,updated_at) values (?,?,?,'MANAGER','ACTIVE',now(),now(),now())",
		    UUID.randomUUID(), property, deputy);
		var chief = residentManagement.detail(deputy, property, person);
		assertThat(chief.name()).isEqualTo("김대표");
		assertThatThrownBy(() -> residentManagement.update(deputy, property, person,
		    new ResidentUpdateRequest("수정 시도", unit, "OWNER", "KEEP", null, null,
		        chief.updatedAt())))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> residentManagement.delete(deputy, property, person,
		    new ResidentDeleteRequest(null, chief.updatedAt())))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(
		    () -> residentManagement.deleteForUnits(deputy, property, List.of(unit), OffsetDateTime.now()))
		    .isInstanceOf(AuthException.class);
		assertThat(jdbc.queryForObject("select name from residents where id=?", String.class, person)).isEqualTo("김대표");
		assertThat(
		    jdbc.queryForObject("select deleted_at from residents where id=?", OffsetDateTime.class, person))
		    .isNull();
	}

	@Autowired
	ManagementAccessService currentAccess;

	/** 한 코드의 두 계정 수락은 Property 잠금으로 직렬화하고 완료 재시도는 권한을 추가하지 않습니다. */
	@Test
	void concurrentPersonalAcceptsCreateOneMembershipAndCurrentAccessTracksRoleChanges() throws Exception {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class, property);
		var issued = personalInvites.issue(user, property, person);
		var input = new ResidentInvitations.Claim(issued.token(), false, null, null, null);
		List<UUID> accounts = List.of(users.saveAndFlush(User.create("동시 수락1", null)).getId(),
		    users.saveAndFlush(User.create("동시 수락2", null)).getId());
		var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Future<Boolean>> attempts = accounts.stream().map(account -> pool.submit(() -> {
				start.await();
				try { personalInvites.accept(account, input); return true; }
				catch (BusinessException exception) { return false; }
			})).toList();
			start.countDown();
			int accepted = 0;
			for (var attempt : attempts) if (attempt.get(10, TimeUnit.SECONDS)) accepted++;
			assertThat(accepted).isEqualTo(1);
		}
		UUID winner = jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person);
		assertThat(currentAccess.getPropertyAccessContext(winner, property).residentEligible()).isTrue();
		personalInvites.accept(winner, input);
		assertThat(jdbc.queryForObject("select count(*) from property_members where property_id=? and user_id=?", Integer.class, property, winner)).isEqualTo(1);
		jdbc.update("update property_members set role='MANAGER' where property_id=? and user_id=?", property, winner);
		assertThat(currentAccess.getPropertyAccessContext(winner, property).role().name()).isEqualTo("MANAGER");
		assertThat(currentAccess.getPropertyAccessContext(winner, property).residentEligible()).isTrue();
		jdbc.update("update property_members set role='RESIDENT' where property_id=? and user_id=?", property, winner);
		assertThatThrownBy(() -> service.workspace(winner, property)).isInstanceOf(AuthException.class);
		jdbc.update("update unit_residents set status='MOVED_OUT' where resident_id=?", person);
		assertThat(currentAccess.getPropertyAccessContext(winner, property).residentEligible()).isFalse();
	}

	/** DB 저장 실패는 주민 연결·초대 소진·권한을 함께 롤백하며 Redis 코드로 재시도할 수 있어야 합니다. */
	@Test
	void personalAcceptStorageFailurePreservesCodeForRetry() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class, property);
		var issued = personalInvites.issue(user, property, person);
		UUID joining = users.saveAndFlush(User.create("저장 재시도", null)).getId();
		var input = new ResidentInvitations.Claim(issued.token(), false, null, null, null);
		jdbc.execute("create function fail_invite_member() returns trigger language plpgsql as $$ begin raise exception 'test'; end $$");
		jdbc.execute("create trigger fail_invite_member before insert on property_members for each row execute function fail_invite_member()");
		try {
			assertThatThrownBy(() -> personalInvites.accept(joining, input)).isInstanceOf(RuntimeException.class);
			assertThat(jdbc.queryForObject("select user_id from residents where id=?", UUID.class, person)).isNull();
			assertThat(jdbc.queryForObject("select status from resident_invitations where id=?", String.class, issued.id())).isEqualTo("ISSUED");
			assertThat(redis.hasKey("membership:invitation:resident:" + issued.id())).isTrue();
		} finally { jdbc.execute("drop function fail_invite_member() cascade"); }
		assertThat(personalInvites.accept(joining, input).status()).isEqualTo("APPROVED");
	}

	/** 직전 스키마에 실제 신청·승인 출처를 복사해 인증 컬럼 제거가 업무 이력을 변경하지 않는지 확인합니다. */
	@Test
	void redisCredentialMigrationRevokesOnlyUnusedCodesAndPreservesSubmittedHistory() {
		List<UUID> people = jdbc.queryForList("select id from residents where property_id=? order by name", UUID.class, property);
		UUID approvedUser = users.saveAndFlush(User.create("승인 이력", null)).getId();
		var approved = personalInvites.issue(user, property, people.get(0));
		personalInvites.accept(approvedUser, new ResidentInvitations.Claim(approved.token(), false, null, null, null));
		UUID correctionUser = users.saveAndFlush(User.create("정정 이력", null)).getId();
		var correction = personalInvites.issue(user, property, people.get(1));
		personalInvites.accept(correctionUser, new ResidentInvitations.Claim(correction.token(), true, "정정 이름", "KEEP", null));
		var unused = personalInvites.issue(user, property, people.get(2));
		var shared = joinCodes.issue(user, property);
		UUID external = users.saveAndFlush(User.create("외부 신청", null)).getId();
		var manager = memberManagement.issue(user, property, null);
		memberManagement.claim(external, manager.code());
		String schema = "redis_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		var old = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .schemas(schema).defaultSchema(schema).target("20261024081150").load();
		old.migrate();
		try {
			for (String table : List.of("users", "properties", "buildings", "units", "residents", "unit_residents", "property_members", "member_role_events", "resident_join_codes"))
				copyPreviousTable(schema, table);
			String columns = jdbc.queryForObject("select string_agg(quote_ident(column_name),',' order by ordinal_position) from information_schema.columns where table_schema='public' and table_name='resident_invitations' and column_name in (select column_name from information_schema.columns where table_schema=? and table_name='resident_invitations')", String.class, schema);
			jdbc.execute("insert into " + schema + ".resident_invitations(" + columns + ") select " + columns + " from resident_invitations");
			jdbc.update("update " + schema + ".resident_invitations set token_encrypted='old-protected-code' where id=?", unused.id());
			columns = jdbc.queryForObject("select string_agg(quote_ident(column_name),',' order by ordinal_position) from information_schema.columns where table_schema='public' and table_name='member_invitations'", String.class);
			jdbc.execute("insert into " + schema + ".member_invitations(" + columns + ") select " + columns.replace("expires_at", "created_at+interval '1 day'") + " from member_invitations");
			String before = jdbc.queryForObject("select row_to_json(i)::text from " + schema + ".resident_invitations i where id=?", String.class, correction.id());
			var upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
			    .schemas(schema).defaultSchema(schema).target("20261025015144")
			    .callbacks(new InvitationCredentialMigrationCallback()).load();
			// 철회 중 장애가 나면 선행 암호문 정리도 롤백되어 구버전 데이터가 부분 변경되지 않아야 합니다.
			jdbc.execute("create function " + schema + ".fail_invitation_revoke() returns trigger language plpgsql as $$ "
			    + "begin if NEW.status='REVOKED' then raise exception 'test revoke failure'; end if; return NEW; end $$");
			jdbc.execute("create trigger fail_invitation_revoke before update on " + schema + ".resident_invitations "
			    + "for each row execute function " + schema + ".fail_invitation_revoke()");
			assertThatThrownBy(upgraded::migrate).isInstanceOf(FlywayException.class);
			assertThat(jdbc.queryForObject("select token_encrypted from " + schema + ".resident_invitations where id=?", String.class, unused.id()))
			    .isEqualTo("old-protected-code");
			assertThat(jdbc.queryForObject("select status from " + schema + ".resident_invitations where id=?", String.class, unused.id()))
			    .isEqualTo("ISSUED");
			jdbc.execute("drop function " + schema + ".fail_invitation_revoke() cascade");
			assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
			upgraded.validate();
			assertThat(jdbc.queryForObject("select status from " + schema + ".resident_invitations where id=?", String.class, unused.id())).isEqualTo("REVOKED");
			assertThat(jdbc.queryForObject("select status from " + schema + ".resident_join_codes where id=?", String.class, shared.id())).isEqualTo("REVOKED");
			assertThat(jdbc.queryForObject("select status from " + schema + ".member_invitations where id=?", String.class, manager.id())).isEqualTo("REQUESTED");
			assertThat(jdbc.queryForObject("select status from " + schema + ".resident_invitations where id=?", String.class, approved.id())).isEqualTo("APPROVED");
			assertThat(jdbc.queryForObject("select (to_jsonb(i)||jsonb_build_object('token_encrypted',null))::text from " + schema + ".resident_invitations i where id=?", String.class, correction.id()))
			    .isEqualTo(jdbc.queryForObject("select ?::jsonb::text", String.class, before));
			assertThat(jdbc.queryForObject("select user_id from " + schema + ".residents where id=?", UUID.class, people.get(0))).isEqualTo(approvedUser);
			jdbc.update("update " + schema + ".member_invitations set expires_at=created_at+interval '30 minutes' where id=?", manager.id());
		} finally { jdbc.execute("drop schema " + schema + " cascade"); }
	}

	/** 적용된 초대 Migration의 체크섬을 고정하고 일반 재시작이 신규 초대를 철회하지 않는지 확인합니다. */
	@Test
	void appliedRedisCredentialMigrationKeepsChecksumAndDoesNotRevokeNewInvitations() {
		UUID person = jdbc.queryForObject("select id from residents where property_id=? and name='김대표'", UUID.class, property);
		var issued = personalInvites.issue(user, property, person);
		var current = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "")
		    .callbacks(new InvitationCredentialMigrationCallback()).load();
		current.validate();
		assertThat(Arrays.stream(current.info().applied())
		    .filter(info -> "20261025015144".equals(info.getVersion().getVersion())).findFirst().orElseThrow().getChecksum())
		    .isEqualTo(832303297);
		assertThat(current.migrate().migrationsExecuted).isZero();
		assertThat(jdbc.queryForObject("select status from resident_invitations where id=?", String.class, issued.id())).isEqualTo("ISSUED");
		assertThat(redis.hasKey("membership:invitation:resident:" + issued.id())).isTrue();
	}

}
