package com.moahome.server.closing.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import com.moahome.server.auth.exception.AuthException;
import com.moahome.server.banking.dto.BankingBalanceResponse;
import com.moahome.server.banking.dto.BankingResponse;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Action;
import com.moahome.server.closing.dto.MonthlySettlementClosing.Request;
import com.moahome.server.closing.dto.MonthlySettlementResponse;
import com.moahome.server.closing.exception.MonthlySettlementException;
import com.moahome.server.closing.repo.MonthlySettlementEventRepository;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.config.AccountSecurityProperties;
import com.moahome.server.membership.domain.PropertyMemberRole;
import com.moahome.server.payment.dto.PaymentResponse;
import com.moahome.server.property.domain.Property;
import com.moahome.server.property.dto.ManagementPropertyResponse;
import com.moahome.server.property.repo.PropertyRepository;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.user.domain.User;
import com.moahome.server.user.service.UserService;
import com.moahome.server.user.support.PostgresTestServer;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MonthlySettlementClosingPersistenceTest {
	private static final String NOVEMBER = "2026-11";
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-04T00:00:00Z"), ZoneOffset.UTC);

	@Test
	void upgradesExistingSourceRowsAndSerializesClosingWithWritesAndRetries() throws Exception {
		try (var postgres = new PostgresTestServer()) {
			var source = new DriverManagerDataSource(postgres.jdbcUrl(), postgres.username(), "");
			var jdbc = new JdbcTemplate(source);
			var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
			Flyway.configure().dataSource(source).target("20261204154623").load().migrate();
			UUID actor = UUID.randomUUID(), manager = UUID.randomUUID(), property = UUID.randomUUID();
			UUID account = UUID.randomUUID(), original = UUID.randomUUID();
			jdbc.update("insert into users(id,display_name,status) values (?, '관리소장', 'ACTIVE')", actor);
			jdbc.update("insert into properties(id,name,address,has_buildings,status,created_at,updated_at) values (?, '관리대상', '테스트 주소', false, 'ACTIVE', now(), now())", property);
			jdbc.update("""
			    insert into bank_accounts(id,property_id,holder_name_snapshot,bank_code,bank_name,account_number_encrypted,
			        account_number_hmac,account_last4,is_primary,valid_from,status,created_at,updated_at,registration_order)
			    values (?,?, '테스트', '081','은행','cipher',?,'1234',true,'2026-01-01','ACTIVE',now(),now(),0)
			    """, account, property, "a".repeat(64));
			addExpense(jdbc, actor, property, account, original, "2026-11-10");
			var flyway = Flyway.configure().dataSource(source).target("20261205035922").load();
			assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
			flyway.validate();
			assertThat(jdbc.queryForObject("select total_amount from expenses where id = ?", Integer.class, original)).isEqualTo(100);

			var access = mock(ManagementAccessService.class);
			when(access.getManagementContext(actor, property)).thenReturn(new ManagementPropertyResponse(property,
			    "관리대상", PropertyMemberRole.ADMIN));
			when(access.getManagementContext(manager, property)).thenReturn(new ManagementPropertyResponse(property,
			    "관리대상", PropertyMemberRole.MANAGER));
			var properties = mock(PropertyRepository.class);
			when(properties.findForUnitUpdate(property)).thenAnswer(invocation -> {
				jdbc.queryForObject("select id from properties where id = ? for update", UUID.class, property);
				return java.util.Optional.of(mock(Property.class));
			});
			var users = mock(UserService.class);
			var user = mock(User.class);
			when(user.getDisplayName()).thenReturn("관리소장");
			when(users.requireActive(actor)).thenReturn(user);
			var settlements = mock(MonthlySettlementService.class);
			when(settlements.get(actor, property, NOVEMBER)).thenReturn(report(property, account, NOVEMBER, "100"));
			when(settlements.get(actor, property, "2026-12")).thenReturn(report(property, account, "2026-12", "200"));
			var service = new MonthlySettlementClosingService(access, properties, users, settlements,
			    new MonthlySettlementEventRepository(jdbc), reportSecurity(), JsonMapper.builder().findAndAddModules().build(), CLOCK);
			var close = new Request(UUID.randomUUID(), Action.CLOSE, 0, null);
			assertThatThrownBy(() -> tx.execute(status -> service.change(manager, property, NOVEMBER, close)))
			    .isInstanceOf(AuthException.class);
			assertThatThrownBy(() -> tx.execute(status -> service.change(actor, property, "2027-01", close)))
			    .isInstanceOf(MonthlySettlementException.class).hasMessage("SETTLEMENT_CLOSE_UNAVAILABLE");
			when(settlements.get(actor, property, NOVEMBER)).thenReturn(report(property, account, NOVEMBER, null));
			assertThatThrownBy(() -> tx.execute(status -> service.change(actor, property, NOVEMBER, close)))
			    .isInstanceOf(MonthlySettlementException.class).hasMessage("SETTLEMENT_CHECK_FAILED");
			when(settlements.get(actor, property, NOVEMBER)).thenReturn(report(property, account, NOVEMBER, "100"));

			// 롤백으로 저장되지 않은 요청 ID는 다시 마감에 사용할 수 있어야 합니다.
			tx.executeWithoutResult(status -> {
				service.change(actor, property, NOVEMBER, close);
				status.setRollbackOnly();
			});
			assertThat(jdbc.queryForObject("select count(*) from monthly_settlement_events", Integer.class)).isZero();
			try (var workers = Executors.newFixedThreadPool(2)) {
				var started = new CountDownLatch(1);
				var stored = new CountDownLatch(1);
				var commit = new CountDownLatch(1);
				var closing = workers.submit(() -> tx.execute(status -> {
					var result = service.change(actor, property, NOVEMBER, close);
					stored.countDown();
					await(commit);
					return result;
				}));
				await(stored);
				var lateWrite = workers.submit(() -> {
					started.countDown();
					return catchThrowable(() -> addExpense(jdbc, actor, property, account, UUID.randomUUID(), "2026-11-30"));
				});
				await(started);
				try {
					assertThatThrownBy(() -> lateWrite.get(150, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
				} finally {
					commit.countDown();
				}
				assertThat(closing.get(5, TimeUnit.SECONDS).revision()).isEqualTo(1);
				assertThat(lateWrite.get(5, TimeUnit.SECONDS)).isInstanceOf(DataIntegrityViolationException.class);
			}

			assertThat(tx.execute(status -> service.change(actor, property, NOVEMBER, close)).revision()).isEqualTo(1);
			assertThatThrownBy(() -> tx.execute(status -> service.change(actor, property, "2026-12", close)))
			    .isInstanceOf(MonthlySettlementException.class).hasMessage("SETTLEMENT_REQUEST_CONFLICT");
			assertThatThrownBy(() -> jdbc.update("delete from monthly_settlement_events"))
			    .isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> jdbc.update("update expenses set expense_date = '2026-12-01' where id = ?", original))
			    .isInstanceOf(DataIntegrityViolationException.class);
			addExpense(jdbc, actor, property, account, UUID.randomUUID(), "2026-12-01");
			addPayment(jdbc, actor, property, account, "2026-12-01");
			assertThatThrownBy(() -> addPayment(jdbc, actor, property, account, "2026-11-30"))
			    .isInstanceOf(DataIntegrityViolationException.class);
			assertThat(service.get(manager, property, NOVEMBER, null).closing().canReopen()).isFalse();
			assertThat(service.get(manager, property, NOVEMBER, null).balances().accounts().getFirst().calculatedBalance()).isEqualTo("100");
			tx.execute(status -> service.change(actor, property, "2026-12", new Request(UUID.randomUUID(), Action.CLOSE, 0, null)));
			var reopen = new Request(UUID.randomUUID(), Action.REOPEN, 1, "거래 정정");
			assertThatThrownBy(() -> tx.execute(status -> service.change(actor, property, NOVEMBER, reopen)))
			    .isInstanceOf(MonthlySettlementException.class).hasMessage("SETTLEMENT_REOPEN_UNAVAILABLE");
			tx.execute(status -> service.change(actor, property, "2026-12", new Request(UUID.randomUUID(), Action.REOPEN, 1, "거래 확인")));

			assertThat(tx.execute(status -> service.change(actor, property, NOVEMBER, reopen)).revision()).isEqualTo(2);
			addExpense(jdbc, actor, property, account, UUID.randomUUID(), "2026-11-30");
			when(settlements.get(actor, property, NOVEMBER)).thenReturn(report(property, account, NOVEMBER, "500"));
			assertThat(service.get(actor, property, NOVEMBER, null).balances().accounts().getFirst().calculatedBalance()).isEqualTo("500");
			assertThat(service.get(actor, property, NOVEMBER, null).closing().history().getFirst().reason()).isEqualTo("거래 정정");
			var closeAgain = new Request(UUID.randomUUID(), Action.CLOSE, 2, null);
			try (var workers = Executors.newFixedThreadPool(2)) {
				var start = new CountDownLatch(1);
				java.util.concurrent.Callable<Integer> retry = () -> {
					await(start);
					return tx.execute(status -> service.change(actor, property, NOVEMBER, closeAgain)).revision();
				};
				var first = workers.submit(retry);
				var second = workers.submit(retry);
				start.countDown();
				assertThat(List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))).containsExactly(3, 3);
			}
			assertThat(service.get(actor, property, NOVEMBER, null).closing().reportRevision()).isEqualTo(3);
			assertThat(service.get(manager, property, NOVEMBER, 1).balances().accounts().getFirst().calculatedBalance()).isEqualTo("100");
			assertThat(service.get(manager, property, NOVEMBER, 3).balances().accounts().getFirst().calculatedBalance()).isEqualTo("500");
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(exception);
		}
	}

	private static void addExpense(JdbcTemplate jdbc, UUID actor, UUID property, UUID account, UUID id, String date) {
		jdbc.update("""
		    insert into expenses(id,property_id,source_type,bank_account_id,expense_date,category_encrypted,total_amount,
		        allocation_mode,save_as_rule,confirmed_by,confirmed_at) values (?,?,'MANUAL',?,?,'cipher',100,'PROPERTY',false,?,now())
		    """, id, property, account, LocalDate.parse(date), actor);
	}

	private static void addPayment(JdbcTemplate jdbc, UUID actor, UUID property, UUID account, String date) {
		jdbc.update("""
		    insert into payments(id,property_id,bank_account_id,payment_date,amount,source_type,payer_name_encrypted,
		        payer_name_hmac,status,receipt_type,manual_purpose,income_category_encrypted,confirmed_by,confirmed_at,created_by,created_at,updated_at)
		    values (?,?,?,?,100,'MANUAL','cipher',?,'CONFIRMED','OTHER','OTHER','cipher',?,now(),?,now(),now())
		    """, UUID.randomUUID(), property, account, LocalDate.parse(date), "a".repeat(64), actor, actor);
	}

	private static PaymentTextSecurity reportSecurity() {
		var encoder = Base64.getEncoder();
		byte[] first = new byte[32], second = new byte[32];
		new java.security.SecureRandom().nextBytes(first);
		new java.security.SecureRandom().nextBytes(second);
		return new PaymentTextSecurity(new AccountSecurityProperties("test", Map.of("test", encoder.encodeToString(first)),
		    encoder.encodeToString(second)));
	}

	private static MonthlySettlementResponse report(UUID property, UUID account, String month, String amount) {
		LocalDate basis = LocalDate.parse("2026-10-31");
		var cash = new BankingBalanceResponse.Workspace(property, month, basis, null, null, List.of(), List.of(), List.of(),
		    List.of(), List.of(), List.of(new BankingBalanceResponse.AccountBalance(account, "통장", "ACTIVE", null, null,
		        basis, amount, 1, amount, basis, null, false, "ACCOUNT_OPENING")), null, null);
		var bank = new BankingResponse.Workspace(property, basis, List.of(), List.of(), List.of(), List.of());
		var ledger = new PaymentResponse.Ledger(property, basis, List.of(), List.of(), List.of(), List.of(), List.of());
		return new MonthlySettlementResponse(property, month, OffsetDateTime.now(CLOCK), bank, cash, ledger);
	}
}
